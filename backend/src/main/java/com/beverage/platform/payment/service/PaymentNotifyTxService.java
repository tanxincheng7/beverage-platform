package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentBizType;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.enums.RefundBizType;
import com.beverage.platform.common.enums.RefundStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentProcessResult;
import com.beverage.platform.common.spi.ReturnRefundCompletedEvent;
import com.beverage.platform.common.spi.ReturnRefundCompletedHook;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.NotifyLogMapper;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.mapper.RefundRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 回调/补偿入账事务（READ_COMMITTED）：金额按分精确校验 → CAS 支付单/退款单 →
 * 业务回写（OrderPaymentFacade / CreditRepaymentSpi）→ 通知日志 SUCCESS，全部在同一 DB 事务内原子完成。
 */
@Service
public class PaymentNotifyTxService {

    private static final Logger log = LoggerFactory.getLogger(PaymentNotifyTxService.class);

    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final NotifyLogMapper notifyLogMapper;
    private final OrderPaymentFacade orderPaymentFacade;
    private final CreditRepaymentRouter creditRepaymentRouter;
    private final RefundTxService refundTxService;
    private final ObjectProvider<ReturnRefundCompletedHook> returnRefundCompletedHookProvider;

    public PaymentNotifyTxService(PaymentRecordMapper paymentRecordMapper, RefundRecordMapper refundRecordMapper,
                                  NotifyLogMapper notifyLogMapper, OrderPaymentFacade orderPaymentFacade,
                                  CreditRepaymentRouter creditRepaymentRouter, RefundTxService refundTxService,
                                  ObjectProvider<ReturnRefundCompletedHook> returnRefundCompletedHookProvider) {
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.notifyLogMapper = notifyLogMapper;
        this.orderPaymentFacade = orderPaymentFacade;
        this.creditRepaymentRouter = creditRepaymentRouter;
        this.refundTxService = refundTxService;
        this.returnRefundCompletedHookProvider = returnRefundCompletedHookProvider;
    }

    public enum SettleResult {
        PROCESSED,
        ALREADY,
        /** 资金已到账但订单已取消/已由其他方式支付不可入账：外层触发自动原路退款 */
        LATE_PAID
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettleResult settlePaymentSuccess(Long notifyLogId, long paymentId, String channel,
                                             String transactionId, BigDecimal callbackAmount,
                                             LocalDateTime notifyTime) {
        PaymentRecord payment = paymentRecordMapper.selectById(paymentId);
        if (payment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        if (!exactAmount(payment.getAmount(), callbackAmount)) {
            throw new BizException(PaymentErrorCode.AMOUNT_MISMATCH);
        }
        if (channel == null || !channel.equals(payment.getChannel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付渠道与支付单不一致");
        }
        if (transactionId == null || transactionId.isBlank()) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "第三方交易号缺失");
        }
        LocalDateTime time = notifyTime == null ? LocalDateTime.now() : notifyTime;
        int affected = paymentRecordMapper.casPaid(payment.getId(), transactionId, time);
        if (affected == 1) {
            if (PaymentBizType.CREDIT_REPAY.name().equals(payment.getBizType())) {
                CreditRepaymentProcessResult result = creditRepaymentRouter.route(new CreditRepaymentNotify(
                        payment.getId(), payment.getPaymentNo(), payment.getOutTradeNo(), transactionId, channel,
                        PaymentAmounts.scale(payment.getAmount()), payment.getOrderId(), payment.getStoreId()));
                if (result == CreditRepaymentProcessResult.ALREADY_SETTLED) {
                    // 还款单此前已结清：本次支付为重复扣款，绝不静默吞掉，同事务落 LATE_PAID 退款单并事务外原路退款
                    log.error("duplicate CREDIT_REPAY payment for already settled repayment: repaymentId={} "
                            + "paymentNo={}", payment.getOrderId(), payment.getPaymentNo());
                    RefundRecord outbox = refundTxService.ensureLatePaymentRefund(payment);
                    log.warn("credit repay duplicate auto refund outbox ready repaymentId={} paymentNo={} "
                            + "outRefundNo={}", payment.getOrderId(), payment.getPaymentNo(), outbox.getOutRefundNo());
                    markLogSuccess(notifyLogId, time);
                    return SettleResult.LATE_PAID;
                }
                markLogSuccess(notifyLogId, time);
                return SettleResult.PROCESSED;
            }
            if (PaymentBizType.ORDER.name().equals(payment.getBizType())) {
                // 锁定订单行，与取消/对公核销/赊销确认串行化，避免已取消订单被回写为已支付
                OrderPaymentSnapshot order = orderPaymentFacade.lockOrderForPayment(payment.getOrderId());
                if (OrderStatus.WAIT_PAY.name().equals(order.status())) {
                    PaymentRecord otherSuccess = paymentRecordMapper.selectOtherSuccessByOrder(payment.getOrderId(),
                            payment.getId());
                    if (otherSuccess == null) {
                        orderPaymentFacade.markPaid(payment.getOrderId(), channel,
                                PaymentAmounts.scale(payment.getAmount()), transactionId);
                        markLogSuccess(notifyLogId, time);
                        return SettleResult.PROCESSED;
                    }
                    // 异常重复扣款（订单仍 WAIT_PAY 却已有另一笔成功支付单）：绝不回滚吞掉已扣款，
                    // 本笔记为 SUCCESS + 同事务幂等落 PENDING 自动退款单（outbox）+ ERROR 告警，回调仍返回成功
                    log.error("duplicate success payment on WAIT_PAY order: orderId={} paymentNo={} existingPaymentNo={}",
                            payment.getOrderId(), payment.getPaymentNo(), otherSuccess.getPaymentNo());
                } else {
                    // 订单已离开 WAIT_PAY（已取消/已由另一支付单成功支付）
                    log.warn("late or duplicate payment auto refund enqueued orderId={} orderStatus={} paymentNo={}",
                            payment.getOrderId(), order.status(), payment.getPaymentNo());
                }
                // 同一本地事务内幂等落 PENDING 自动退款单（outbox：幂等键 refund:late-pay:{paymentId}，按 payment_id 核验上限），
                // 事务提交后由外层调用渠道退款；发送失败/崩溃由补偿服务按同一 out_refund_no 重试/查单
                RefundRecord outbox = refundTxService.ensureLatePaymentRefund(payment);
                log.warn("auto refund outbox ready orderId={} paymentNo={} outRefundNo={}",
                        payment.getOrderId(), payment.getPaymentNo(), outbox.getOutRefundNo());
                markLogSuccess(notifyLogId, time);
                return SettleResult.LATE_PAID;
            }
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "未知支付业务类型");
        }
        PaymentRecord latest = paymentRecordMapper.selectById(payment.getId());
        if (latest != null && (PaymentStatus.SUCCESS.name().equals(latest.getStatus())
                || PaymentStatus.REFUNDED.name().equals(latest.getStatus()))) {
            if (!transactionId.equals(latest.getTransactionId())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "交易号与已入账支付单记录不一致");
            }
            markLogSuccess(notifyLogId, time);
            if (PaymentBizType.ORDER.name().equals(payment.getBizType()) && payment.getOrderId() != null) {
                OrderPaymentSnapshot order = orderPaymentFacade.lockOrderForPayment(payment.getOrderId());
                boolean cancelled = OrderStatus.CANCELLED.name().equals(order.status());
                boolean duplicateSuccess = OrderStatus.WAIT_PAY.name().equals(order.status())
                        && paymentRecordMapper.selectOtherSuccessByOrder(payment.getOrderId(), payment.getId()) != null;
                if (cancelled || duplicateSuccess) {
                    // 重复回调兜底：幂等补建/复用 outbox 退款单并重触发自动退款（不双退）
                    refundTxService.ensureLatePaymentRefund(payment);
                    return SettleResult.LATE_PAID;
                }
            }
            return SettleResult.ALREADY;
        }
        throw new BizException(PaymentErrorCode.STATUS_INVALID);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SettleResult settleRefundSuccess(Long notifyLogId, long refundId, String thirdRefundId,
                                            String outRefundNo, BigDecimal callbackRefundAmount,
                                            LocalDateTime successTime) {
        RefundRecord refund = refundRecordMapper.selectById(refundId);
        if (refund == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        if (!exactAmount(refund.getRefundAmount(), callbackRefundAmount)) {
            throw new BizException(PaymentErrorCode.AMOUNT_MISMATCH);
        }
        LocalDateTime time = successTime == null ? LocalDateTime.now() : successTime;
        String third = thirdRefundId == null || thirdRefundId.isBlank()
                ? refund.getThirdRefundId() : thirdRefundId;
        String outNo = outRefundNo == null || outRefundNo.isBlank() ? refund.getOutRefundNo() : outRefundNo;
        int affected = refundRecordMapper.casSuccess(refund.getId(), third, outNo, time);
        if (affected == 1) {
            if (refund.getPaymentId() != null) {
                int payAffected = paymentRecordMapper.applyRefund(refund.getPaymentId(),
                        PaymentAmounts.scale(refund.getRefundAmount()));
                if (payAffected != 1) {
                    throw new BizException(PaymentErrorCode.REFUND_EXCEEDS);
                }
                // 仅整单自助秒退（订单处于 REFUNDING 且非售后退货退款）才回写订单 REFUNDED；
                // 部分退款/售后退货退款/迟到支付自动退款/赊销还款重复扣款退款仅回写支付单，绝不误改订单状态
                if (!RefundBizType.CREDIT_REPAY.name().equals(refund.getBizType())) {
                    OrderPaymentSnapshot order = orderPaymentFacade.getOrderForPayment(refund.getOrderId());
                    if (OrderStatus.REFUNDING.name().equals(order.status()) && refund.getReturnId() == null) {
                        orderPaymentFacade.markRefundCompleted(refund.getOrderId(),
                                PaymentAmounts.scale(refund.getRefundAmount()));
                    }
                    if (refund.getReturnId() != null && isAfterSaleRefund(refund.getBizType())) {
                        ReturnRefundCompletedHook hook = returnRefundCompletedHookProvider.getIfAvailable();
                        if (hook != null) {
                            hook.onReturnRefundCompleted(new ReturnRefundCompletedEvent(refund.getReturnId(),
                                    refund.getOrderId(), refund.getId(), refund.getBizType(),
                                    PaymentAmounts.scale(refund.getRefundAmount()), time));
                        }
                    }
                }
            }
            markLogSuccess(notifyLogId, LocalDateTime.now());
            return SettleResult.PROCESSED;
        }
        RefundRecord latest = refundRecordMapper.selectById(refund.getId());
        if (latest != null && RefundStatus.SUCCESS.name().equals(latest.getStatus())) {
            markLogSuccess(notifyLogId, LocalDateTime.now());
            return SettleResult.ALREADY;
        }
        throw new BizException(PaymentErrorCode.STATUS_INVALID);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void settleRefundFailed(Long notifyLogId, long refundId, String errorMsg) {
        int affected = refundRecordMapper.casFailed(refundId, truncate(errorMsg, 500));
        if (affected == 0) {
            RefundRecord latest = refundRecordMapper.selectById(refundId);
            if (latest == null) {
                throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
            }
            if (!RefundStatus.SUCCESS.name().equals(latest.getStatus())
                    && !RefundStatus.FAILED.name().equals(latest.getStatus())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID);
            }
            // 已 SUCCESS 的退款不被迟到失败回调改写；已 FAILED 幂等
        }
        markLogSuccess(notifyLogId, LocalDateTime.now());
    }

    private static boolean isAfterSaleRefund(String bizType) {
        return RefundBizType.RETURN_GOODS.name().equals(bizType)
                || RefundBizType.DAMAGE_REFUND.name().equals(bizType);
    }

    private void markLogSuccess(Long notifyLogId, LocalDateTime time) {
        if (notifyLogId != null) {
            notifyLogMapper.markSuccess(notifyLogId, time);
        }
    }

    private static boolean exactAmount(BigDecimal expected, BigDecimal actual) {
        if (expected == null || actual == null) {
            return false;
        }
        try {
            return PaymentAmounts.toCents(expected) == PaymentAmounts.toCents(actual);
        } catch (BizException e) {
            return false;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
