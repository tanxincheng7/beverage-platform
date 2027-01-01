package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentBizType;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditRepaymentSpi;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 支付单短事务操作（与网关 HTTP 调用严格分离）：落 PAYING 单、回写 prepay_id、置失败/关闭。
 */
@Service
public class PaymentRecordTxService {

    private final PaymentRecordMapper paymentRecordMapper;
    private final OrderPaymentFacade orderPaymentFacade;
    private final ObjectProvider<CreditRepaymentSpi> creditRepaymentSpiProvider;

    public PaymentRecordTxService(PaymentRecordMapper paymentRecordMapper, OrderPaymentFacade orderPaymentFacade,
                                  ObjectProvider<CreditRepaymentSpi> creditRepaymentSpiProvider) {
        this.paymentRecordMapper = paymentRecordMapper;
        this.orderPaymentFacade = orderPaymentFacade;
        this.creditRepaymentSpiProvider = creditRepaymentSpiProvider;
    }

    public record PaymentAttempt(PaymentRecord record) {
    }

    /**
     * 短事务 1：先对订单行 SELECT ... FOR UPDATE 串行化同一订单的全部支付创建（线上各渠道与对公回单），
     * 以锁定后的最新订单快照校验归属/状态/待核销，再保证全局仅一条 PAYING 支付单：
     * 同渠道复用（同 out_trade_no 幂等），其他渠道存在 PAYING 则 409 PAY_409_001。
     * 幂等键 pay:{orderNo}:{channel}:{attemptNo} 中 attemptNo 取数据库计数 + 1（唯一索引兜底）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentAttempt prepareOnlinePayment(Long orderId, Long currentStoreId, PaymentChannel channel) {
        OrderPaymentSnapshot snap = orderPaymentFacade.lockOrderForPayment(orderId);
        if (!Objects.equals(snap.storeId(), currentStoreId)) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        if (!SettlementType.CASH.name().equals(snap.settlementType())
                || !OrderStatus.WAIT_PAY.name().equals(snap.status())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID);
        }
        if (OfflineVerifyStatus.WAIT_VERIFY.name().equals(snap.offlineVerifyStatus())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "订单对公转账回单待财务核销，暂不可发起线上支付");
        }
        PaymentRecord activeAny = paymentRecordMapper.selectActivePayingByOrder(orderId);
        if (activeAny != null) {
            if (!channel.name().equals(activeAny.getChannel())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "订单存在进行中的其他渠道支付单，请先完成该支付");
            }
            return new PaymentAttempt(activeAny);
        }
        for (int tries = 0; tries < 3; tries++) {
            PaymentRecord active = paymentRecordMapper.selectActivePaying(orderId, channel.name());
            if (active != null) {
                return new PaymentAttempt(active);
            }
            int attemptNo = paymentRecordMapper.countByOrderAndChannel(orderId, channel.name()) + 1;
            String idempotentKey = "pay:" + snap.orderNo() + ":" + channel.name() + ":" + attemptNo;
            PaymentRecord record = new PaymentRecord();
            record.setPaymentNo("PAY" + IdWorker.getId());
            record.setOrderId(orderId);
            record.setOrderNo(snap.orderNo());
            record.setStoreId(snap.storeId());
            record.setBizType(PaymentBizType.ORDER.name());
            record.setChannel(channel.name());
            record.setAmount(PaymentAmounts.scale(snap.totalAmount()));
            record.setStatus(PaymentStatus.PAYING.name());
            record.setOutTradeNo(record.getPaymentNo());
            record.setOfflineVerifyStatus(OfflineVerifyStatus.NOT_REQUIRED.name());
            record.setRefundedAmount(PaymentAmounts.scale(BigDecimal.ZERO));
            record.setIdempotentKey(idempotentKey);
            try {
                paymentRecordMapper.insert(record);
                return new PaymentAttempt(record);
            } catch (DuplicateKeyException e) {
                PaymentRecord existing = paymentRecordMapper.selectByIdempotentKey(idempotentKey);
                if (existing != null && PaymentStatus.PAYING.name().equals(existing.getStatus())) {
                    return new PaymentAttempt(existing);
                }
            }
        }
        throw new BizException(CommonErrorCode.CONFLICT, "发起支付并发冲突，请重试");
    }

    /**
     * 赊销还款线上支付短事务：仅创建/复用本还款单（order_id=repaymentId）的 CREDIT_REPAY PAYING 支付单，
     * 金额与渠道由 credit 从还款单后端读取后传入；同还款单存在其他渠道 PAYING 单则 409 PAY_409_001。
     * 幂等键 pay:{repaymentNo}:{channel}:{attemptNo}。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentAttempt prepareCreditRepayPayment(Long repaymentId, String repaymentNo, Long storeId,
                                                    BigDecimal amount, PaymentChannel channel) {
        if (repaymentId == null || repaymentNo == null || repaymentNo.isBlank() || storeId == null
                || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || channel == null
                || channel == PaymentChannel.OFFLINE_TRANSFER) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "还款支付参数不合法");
        }
        BigDecimal scaled = PaymentAmounts.scale(amount);
        // 先锁定还款单行并强制校验 status == PENDING（跨模块经 CreditRepaymentSpi），防并发生成第二笔支付单
        CreditRepaymentSpi repaymentSpi = creditRepaymentSpiProvider.getIfAvailable();
        if (repaymentSpi == null) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "赊销还款回调路由未实现");
        }
        repaymentSpi.lockPendingRepaymentForPayment(repaymentId, repaymentNo, storeId, scaled, channel.name());
        PaymentRecord activeAny = paymentRecordMapper.selectActivePayingCreditRepay(repaymentId);
        if (activeAny != null) {
            if (!channel.name().equals(activeAny.getChannel())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "还款单存在进行中的其他渠道支付单，请先完成该支付");
            }
            return new PaymentAttempt(activeAny);
        }
        for (int tries = 0; tries < 3; tries++) {
            int attemptNo = paymentRecordMapper.countByOrderChannelAndBizType(repaymentId, channel.name(),
                    PaymentBizType.CREDIT_REPAY.name()) + 1;
            String idempotentKey = "pay:" + repaymentNo + ":" + channel.name() + ":" + attemptNo;
            PaymentRecord record = new PaymentRecord();
            record.setPaymentNo("PAY" + IdWorker.getId());
            record.setOrderId(repaymentId);
            record.setOrderNo(repaymentNo);
            record.setStoreId(storeId);
            record.setBizType(PaymentBizType.CREDIT_REPAY.name());
            record.setChannel(channel.name());
            record.setAmount(scaled);
            record.setStatus(PaymentStatus.PAYING.name());
            record.setOutTradeNo(record.getPaymentNo());
            record.setOfflineVerifyStatus(OfflineVerifyStatus.NOT_REQUIRED.name());
            record.setRefundedAmount(PaymentAmounts.scale(BigDecimal.ZERO));
            record.setIdempotentKey(idempotentKey);
            try {
                paymentRecordMapper.insert(record);
                return new PaymentAttempt(record);
            } catch (DuplicateKeyException e) {
                PaymentRecord existing = paymentRecordMapper.selectByIdempotentKey(idempotentKey);
                if (existing != null && PaymentStatus.PAYING.name().equals(existing.getStatus())) {
                    return new PaymentAttempt(existing);
                }
            }
        }
        throw new BizException(CommonErrorCode.CONFLICT, "发起还款支付并发冲突，请重试");
    }

    /** 短事务 2a：网关下单成功 CAS 回写 prepay_id（仅 PAYING 且无 prepay 或同值）；返回是否落库成功 */
    @Transactional
    public boolean updatePrepayId(long paymentId, String prepayId) {
        return paymentRecordMapper.casPrepayId(paymentId, prepayId) == 1;
    }

    /** 短事务 2b：仅 PAYING 且 prepay_id IS NULL 的支付单才允许 CAS 置 FAILED；返回受影响行数 == 1 */
    @Transactional
    public boolean markPayFailed(long paymentId) {
        return paymentRecordMapper.casPayFailed(paymentId) == 1;
    }

    /** 读取支付单最新状态（用于 CAS 落败后的终态核对） */
    public PaymentRecord findPayment(long paymentId) {
        return paymentRecordMapper.selectById(paymentId);
    }

    /** 补偿关单：CAS PAYING -> CLOSED */
    @Transactional
    public boolean closePayment(long paymentId, LocalDateTime closeTime) {
        return paymentRecordMapper.casClosed(paymentId, closeTime) == 1;
    }
}
