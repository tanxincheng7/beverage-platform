package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.PaymentBizType;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.enums.RefundBizType;
import com.beverage.platform.common.enums.RefundStatus;
import com.beverage.platform.common.enums.RefundType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.mapper.RefundRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 退款单事务操作：锁定原支付单行（SELECT ... FOR UPDATE）后做累计可退校验与幂等落单，
 * 超额抛 PAY_409_004；唯一键冲突视作幂等返回既有记录。
 */
@Service
public class RefundTxService {

    private final RefundRecordMapper refundRecordMapper;
    private final PaymentRecordMapper paymentRecordMapper;

    public RefundTxService(RefundRecordMapper refundRecordMapper, PaymentRecordMapper paymentRecordMapper) {
        this.refundRecordMapper = refundRecordMapper;
        this.paymentRecordMapper = paymentRecordMapper;
    }

    public record PreparedRefund(RefundRecord refund, PaymentRecord payment) {
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PreparedRefund prepareRefund(RefundCreateCommand command) {
        validateCommand(command);
        // 强绑定指定 paymentId：先锁支付单行，再校验归属订单/渠道/状态，防止跨支付单挂错账
        PaymentRecord lockedPayment = paymentRecordMapper.selectByIdForUpdate(command.paymentId());
        if (lockedPayment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND, "支付单不存在");
        }
        validatePaymentForRefund(lockedPayment, command);
        RefundRecord existing = findExisting(command);
        if (existing != null) {
            return existingPrepared(existing, command, lockedPayment);
        }
        BigDecimal amount = PaymentAmounts.scale(command.amount());
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款金额必须大于 0");
        }
        BigDecimal used = refundRecordMapper.sumActiveRefundAmount(lockedPayment.getId());
        if (used == null) {
            used = BigDecimal.ZERO;
        }
        if (used.add(amount).compareTo(lockedPayment.getAmount()) > 0) {
            throw new BizException(PaymentErrorCode.REFUND_EXCEEDS);
        }
        RefundRecord record = new RefundRecord();
        record.setRefundNo("REF" + IdWorker.getId());
        record.setPaymentId(lockedPayment.getId());
        record.setOrderId(lockedPayment.getOrderId());
        record.setOrderNo(lockedPayment.getOrderNo());
        record.setStoreId(lockedPayment.getStoreId());
        record.setReturnId(command.returnId());
        record.setBizType(command.bizType());
        record.setRefundType(command.refundType());
        record.setChannel(lockedPayment.getChannel());
        record.setRefundAmount(amount);
        record.setStatus(RefundStatus.PENDING.name());
        record.setOutRefundNo(command.outRefundNo());
        record.setReason(truncate(command.reason(), 255));
        record.setIdempotentKey(command.idempotentKey());
        record.setRetryCount(0);
        try {
            refundRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            RefundRecord dup = refundRecordMapper.selectByIdempotentKeyForUpdate(command.idempotentKey());
            if (dup == null && command.outRefundNo() != null) {
                dup = refundRecordMapper.selectByOutRefundNoForUpdate(command.outRefundNo());
            }
            if (dup == null) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID);
            }
            return existingPrepared(dup, command, lockedPayment);
        }
        return new PreparedRefund(record, lockedPayment);
    }

    /**
     * 迟到支付/重复扣款自动退款 outbox 落单（REQUIRED 事务传播：可在入账事务内加入同一事务）：
     * 幂等键 refund:late-pay:{paymentId}、out_refund_no={paymentNo}:late；锁定该支付单行并按 payment_id
     * 单独核验累计可退上限，绝不与该订单下其他支付单混淆。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RefundRecord ensureLatePaymentRefund(PaymentRecord payment) {
        if (payment == null || payment.getId() == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        return ensureLateRefundOutbox(payment, "refund:late-pay:" + payment.getId(),
                payment.getPaymentNo() + ":late", 0);
    }

    /**
     * 迟到/重复扣款自动退款受控重试：旧尝试确认未退成功后派生新尝试（旧 FAILED 行保留审计）。
     * 幂等键 refund:late-pay:{paymentId}:{attemptSeq}、out_refund_no={paymentNo}:late:{attemptSeq}（attemptSeq 从 2 起）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RefundRecord ensureLatePaymentRetryAttempt(PaymentRecord payment, int attemptSeq, int retryCount) {
        if (payment == null || payment.getId() == null || attemptSeq < 2) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "自动退款重试参数不合法");
        }
        return ensureLateRefundOutbox(payment, "refund:late-pay:" + payment.getId() + ":" + attemptSeq,
                payment.getPaymentNo() + ":late:" + attemptSeq, Math.max(0, retryCount));
    }

    private RefundRecord ensureLateRefundOutbox(PaymentRecord payment, String idempotentKey, String outRefundNo,
                                                int retryCount) {
        RefundRecord existing = refundRecordMapper.selectByIdempotentKey(idempotentKey);
        if (existing != null) {
            return existing;
        }
        existing = refundRecordMapper.selectByOutRefundNo(outRefundNo);
        if (existing != null) {
            return existing;
        }
        PaymentRecord locked = paymentRecordMapper.selectByIdForUpdate(payment.getId());
        if (locked == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        existing = refundRecordMapper.selectByIdempotentKeyForUpdate(idempotentKey);
        if (existing != null) {
            return existing;
        }
        existing = refundRecordMapper.selectByOutRefundNoForUpdate(outRefundNo);
        if (existing != null) {
            return existing;
        }
        BigDecimal amount = PaymentAmounts.scale(locked.getAmount());
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款金额必须大于 0");
        }
        BigDecimal used = refundRecordMapper.sumActiveRefundAmount(locked.getId());
        if (used == null) {
            used = BigDecimal.ZERO;
        }
        if (used.add(amount).compareTo(locked.getAmount()) > 0) {
            throw new BizException(PaymentErrorCode.REFUND_EXCEEDS);
        }
        RefundRecord record = new RefundRecord();
        record.setRefundNo("REF" + IdWorker.getId());
        record.setPaymentId(locked.getId());
        record.setOrderId(locked.getOrderId());
        record.setOrderNo(locked.getOrderNo());
        record.setStoreId(locked.getStoreId());
        record.setBizType(PaymentBizType.CREDIT_REPAY.name().equals(locked.getBizType())
                ? RefundBizType.CREDIT_REPAY.name() : RefundBizType.ORDER_CANCEL.name());
        record.setRefundType(RefundType.ORIGINAL.name());
        record.setChannel(locked.getChannel());
        record.setRefundAmount(amount);
        record.setStatus(RefundStatus.PENDING.name());
        record.setOutRefundNo(outRefundNo);
        record.setReason("LATE_PAY_AUTO_REFUND");
        record.setIdempotentKey(idempotentKey);
        record.setRetryCount(retryCount);
        try {
            refundRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            RefundRecord dup = refundRecordMapper.selectByIdempotentKeyForUpdate(idempotentKey);
            if (dup == null) {
                dup = refundRecordMapper.selectByOutRefundNoForUpdate(outRefundNo);
            }
            if (dup == null) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID);
            }
            return dup;
        }
        return record;
    }

    @Transactional
    public boolean markProcessing(long refundId, String thirdRefundId, String outRefundNo) {
        RefundRecord record = requireRefund(refundId);
        String third = thirdRefundId == null || thirdRefundId.isBlank() ? record.getThirdRefundId() : thirdRefundId;
        String outNo = outRefundNo == null || outRefundNo.isBlank() ? record.getOutRefundNo() : outRefundNo;
        return refundRecordMapper.casProcessing(refundId, third, outNo) == 1;
    }

    @Transactional
    public boolean markFailed(long refundId, String errorMsg) {
        return refundRecordMapper.casFailed(refundId, truncate(errorMsg, 500)) == 1;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void recordRetryError(long refundId, String errorMsg) {
        refundRecordMapper.recordRetryError(refundId, truncate(errorMsg, 500));
    }

    /** 自动退款重试耗尽 ERROR ALERT 去重：首次或超过 6 小时冷却返回 true */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean claimFailedRefundAlert(long refundId) {
        return refundRecordMapper.touchFailedRetryAlert(refundId) == 1;
    }

    public java.util.List<RefundRecord> listByReturnId(Long returnId) {
        if (returnId == null) {
            return java.util.List.of();
        }
        return refundRecordMapper.selectByReturnId(returnId);
    }

    public java.util.List<RefundRecord> listByPaymentId(Long paymentId) {
        if (paymentId == null) {
            return java.util.List.of();
        }
        return refundRecordMapper.selectByPaymentId(paymentId);
    }

    private RefundRecord requireRefund(long refundId) {
        RefundRecord record = refundRecordMapper.selectById(refundId);
        if (record == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        return record;
    }

    private RefundRecord findExisting(RefundCreateCommand command) {
        RefundRecord existing = refundRecordMapper.selectByIdempotentKey(command.idempotentKey());
        if (existing == null && command.outRefundNo() != null) {
            existing = refundRecordMapper.selectByOutRefundNo(command.outRefundNo());
        }
        return existing;
    }

    private PreparedRefund existingPrepared(RefundRecord existing, RefundCreateCommand command,
                                             PaymentRecord lockedPayment) {
        if (existing.getPaymentId() == null || !existing.getPaymentId().equals(command.paymentId())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "退款幂等键与支付单不匹配");
        }
        return new PreparedRefund(existing, lockedPayment);
    }

    private void validatePaymentForRefund(PaymentRecord payment, RefundCreateCommand command) {
        if (!Objects.equals(payment.getOrderId(), command.orderId())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "支付单与订单不匹配");
        }
        if (command.payChannel() != null && !command.payChannel().isBlank()
                && !command.payChannel().equals(payment.getChannel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付渠道与支付单不一致");
        }
        if (!PaymentStatus.SUCCESS.name().equals(payment.getStatus())
                && !PaymentStatus.REFUNDED.name().equals(payment.getStatus())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "支付单状态不允许退款");
        }
        if (PaymentChannel.OFFLINE_TRANSFER.name().equals(payment.getChannel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "线下对公转账不支持原路自动退款");
        }
    }

    private void validateCommand(RefundCreateCommand command) {
        if (command == null || command.paymentId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "paymentId 不能为空");
        }
        if (command.orderId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "orderId 不能为空");
        }
        if (command.idempotentKey() == null || command.idempotentKey().isBlank()
                || command.idempotentKey().length() > 128) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退款幂等键不合法");
        }
        if (command.outRefundNo() == null || command.outRefundNo().isBlank() || command.outRefundNo().length() > 64) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "商户退款单号不合法");
        }
        try {
            RefundBizType.valueOf(command.bizType() == null ? "" : command.bizType());
            RefundType.valueOf(command.refundType() == null ? "" : command.refundType());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退款业务类型或退款类型不合法");
        }
        if (Objects.isNull(command.amount())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退款金额不能为空");
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
