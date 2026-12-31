package com.beverage.platform.payment.service;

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
import com.beverage.platform.payment.gateway.PayRefundResult;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 退款编排（非事务外层）：事务 1 落/复用退款单 → 事务外调用渠道退款 API → 事务 2 更新
 * PROCESSING / SUCCESS（累计退款 + markRefundCompleted）/ FAILED；网络异常保持 PENDING 供补偿重试。
 */
@Service
public class RefundService {

    private final RefundTxService refundTxService;
    private final PaymentNotifyTxService paymentNotifyTxService;
    private final PaymentGatewayRouter gatewayRouter;

    public RefundService(RefundTxService refundTxService, PaymentNotifyTxService paymentNotifyTxService,
                         PaymentGatewayRouter gatewayRouter) {
        this.refundTxService = refundTxService;
        this.paymentNotifyTxService = paymentNotifyTxService;
        this.gatewayRouter = gatewayRouter;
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
