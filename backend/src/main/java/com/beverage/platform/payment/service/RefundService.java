package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.RefundStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.gateway.GatewayRefundState;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PayRefundCommand;
import com.beverage.platform.payment.gateway.PayRefundQueryResult;
import com.beverage.platform.payment.gateway.PayRefundResult;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 退款编排（非事务外层）：事务 1 落/复用退款单 → 事务外调用渠道退款 API → 事务 2 更新
 * PROCESSING / SUCCESS（累计退款 + markRefundCompleted）/ FAILED；网络异常保持 PENDING 供补偿重试。
 * 售后退款旧记录为 FAILED 时支持受控重试：先查单确认旧尝试未成功，再派生新尝试（旧 FAILED 行保留审计）。
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final RefundTxService refundTxService;
    private final PaymentNotifyTxService paymentNotifyTxService;
    private final PaymentGatewayRouter gatewayRouter;
    private final PaymentRecordMapper paymentRecordMapper;

    public RefundService(RefundTxService refundTxService, PaymentNotifyTxService paymentNotifyTxService,
                         PaymentGatewayRouter gatewayRouter, PaymentRecordMapper paymentRecordMapper) {
        this.refundTxService = refundTxService;
        this.paymentNotifyTxService = paymentNotifyTxService;
        this.gatewayRouter = gatewayRouter;
        this.paymentRecordMapper = paymentRecordMapper;
    }

    public void createRefundAndTrigger(RefundCreateCommand command) {
        RefundTxService.PreparedRefund prepared = refundTxService.prepareRefund(command);
        RefundRecord record = prepared.refund();
        if (!RefundStatus.PENDING.name().equals(record.getStatus())) {
            // 已 SUCCESS/PROCESSING/FAILED/CLOSED：幂等返回，不重复发起
            return;
        }
        PaymentRecord payment = prepared.payment();
        if (payment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        PayGateway gateway = gatewayRouter.gatewayFor(PaymentChannel.valueOf(record.getChannel()));
        PayRefundCommand gatewayCommand = buildRefundCommand(record, payment);
        PayRefundResult result;
        try {
            result = gateway.refund(gatewayCommand);
        } catch (RuntimeException e) {
            refundTxService.recordRetryError(record.getId(), errorSummary(e));
            throw e;
        }
        applyRefundResult(record.getId(), result);
    }

    /**
     * 售后退款受控触发/重试（非事务外层）：
     * - 已存在 SUCCESS 退款：直接返回（绝不重复退款）；
     * - 存在 PENDING/PROCESSING 尝试：沿该尝试幂等推进（PENDING 继续以相同 out_refund_no 发送）；
     * - 仅存在 FAILED/CLOSED 旧尝试：先调用渠道 queryRefund 查旧尝试，渠道实际 SUCCESS 则直接收敛为 SUCCESS；
     *   PROCESSING 则标记处理中等待补偿；仅确认未成功（NOT_FOUND/CLOSED/ABNORMAL）才派生新尝试：
     *   out_refund_no=returnNo+":R"+attemptSeq、idempotent_key=refund:{returnId}:ORIGINAL:{attemptSeq}，旧 FAILED 行保留审计。
     */
    public void triggerAfterSaleRefund(RefundCreateCommand base) {
        if (base == null || base.returnId() == null) {
            createRefundAndTrigger(base);
            return;
        }
        List<RefundRecord> records = refundTxService.listByReturnId(base.returnId());
        if (records.stream().anyMatch(r -> RefundStatus.SUCCESS.name().equals(r.getStatus()))) {
            return;
        }
        RefundRecord active = null;
        for (RefundRecord r : records) {
            if (RefundStatus.PENDING.name().equals(r.getStatus())
                    || RefundStatus.PROCESSING.name().equals(r.getStatus())) {
                active = r;
            }
        }
        if (active != null) {
            RefundCreateCommand activeCommand = new RefundCreateCommand(active.getPaymentId(), active.getOrderId(),
                    active.getChannel(), active.getIdempotentKey(), active.getOutRefundNo(),
                    PaymentAmounts.scale(active.getRefundAmount()), active.getBizType(), active.getRefundType(),
                    active.getReason(), active.getReturnId());
            createRefundAndTrigger(activeCommand);
            return;
        }
        RefundRecord failed = null;
        for (RefundRecord r : records) {
            if (RefundStatus.FAILED.name().equals(r.getStatus()) || RefundStatus.CLOSED.name().equals(r.getStatus())) {
                failed = r;
            }
        }
        if (failed == null) {
            createRefundAndTrigger(base);
            return;
        }
        Long failedPaymentId = failed.getPaymentId() != null ? failed.getPaymentId() : base.paymentId();
        PaymentRecord oldPayment = failedPaymentId == null ? null : paymentRecordMapper.selectById(failedPaymentId);
        if (oldPayment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND, "原支付单不存在，无法重试退款");
        }
        String failedChannel = failed.getChannel() != null ? failed.getChannel() : base.payChannel();
        PayGateway gateway = gatewayRouter.gatewayFor(PaymentChannel.valueOf(failedChannel));
        PayRefundQueryResult query;
        try {
            query = gateway.queryRefund(failed.getOutRefundNo(), oldPayment.getOutTradeNo());
        } catch (RuntimeException e) {
            log.error("retry after-sale refund query failed returnId={} oldOutRefundNo={} error={}",
                    base.returnId(), failed.getOutRefundNo(), errorSummary(e));
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "渠道退款查单失败，暂缓重试以避免重复退款");
        }
        if (query == null) {
            query = new PayRefundQueryResult(null, failed.getOutRefundNo(), GatewayRefundState.NOT_FOUND, null, null);
        }
        if (query.state() == GatewayRefundState.SUCCESS) {
            BigDecimal amount = query.refundAmount() != null ? PaymentAmounts.scale(query.refundAmount())
                    : PaymentAmounts.scale(failed.getRefundAmount());
            paymentNotifyTxService.settleRefundSuccess(null, failed.getId(), query.refundId(),
                    failed.getOutRefundNo(), amount, query.successTime());
            return;
        }
        if (query.state() == GatewayRefundState.PROCESSING) {
            refundTxService.markProcessing(failed.getId(), query.refundId(), failed.getOutRefundNo());
            return;
        }
        if (query.state() != GatewayRefundState.NOT_FOUND && query.state() != GatewayRefundState.CLOSED
                && query.state() != GatewayRefundState.ABNORMAL) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "渠道退款状态未知，暂缓重试");
        }
        String returnNo = base.outRefundNo() != null && base.outRefundNo().endsWith(":R")
                ? base.outRefundNo().substring(0, base.outRefundNo().length() - 2) : base.outRefundNo();
        int attemptSeq = records.size() + 1;
        String newKey = "refund:" + base.returnId() + ":ORIGINAL:" + attemptSeq;
        String newOutRefundNo = returnNo + ":R" + attemptSeq;
        RefundCreateCommand retryCommand = new RefundCreateCommand(base.paymentId(), base.orderId(),
                base.payChannel(), newKey, newOutRefundNo, PaymentAmounts.scale(base.amount()), base.bizType(),
                base.refundType(), base.reason(), base.returnId());
        createRefundAndTrigger(retryCommand);
    }

    /** 按渠道退款结果推进退款单（非事务：内部各步独立短事务；幂等） */
    public void applyRefundResult(long refundId, PayRefundResult result) {
        if (result == null || result.state() == null) {
            refundTxService.recordRetryError(refundId, "渠道退款返回为空");
            return;
        }
        GatewayRefundState state = result.state();
        if (state == GatewayRefundState.SUCCESS) {
            if (result.refundAmount() == null) {
                throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "渠道退款结果缺少金额");
            }
            paymentNotifyTxService.settleRefundSuccess(null, refundId, result.refundId(), result.outRefundNo(),
                    PaymentAmounts.scale(result.refundAmount()), result.successTime());
        } else if (state == GatewayRefundState.PROCESSING) {
            refundTxService.markProcessing(refundId, result.refundId(), result.outRefundNo());
        } else {
            refundTxService.markFailed(refundId, "渠道退款状态: " + state.name());
        }
    }

    public static PayRefundCommand buildRefundCommand(RefundRecord record, PaymentRecord payment) {
        return new PayRefundCommand(PaymentChannel.valueOf(record.getChannel()), payment.getOutTradeNo(),
                payment.getTransactionId(), record.getOutRefundNo(), PaymentAmounts.scale(payment.getAmount()),
                PaymentAmounts.scale(record.getRefundAmount()), record.getReason());
    }

    public static String errorSummary(RuntimeException e) {
        if (e instanceof BizException be) {
            return truncate(be.getErrorCode().code() + " " + be.getMessage(), 500);
        }
        return truncate(e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()), 500);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
