package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.enums.RefundStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.facade.PaymentCompensationFacade;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.gateway.GatewayRefundState;
import com.beverage.platform.payment.gateway.GatewayTradeState;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PayOrderQueryResult;
import com.beverage.platform.payment.gateway.PayRefundQueryResult;
import com.beverage.platform.payment.gateway.PayRefundResult;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.mapper.RefundRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 主动查单与退款补偿服务（供后续 job 调度）：
 * - 扫 PAYING 超 3 分钟支付单：queryOrder SUCCESS 走与回调相同的幂等入账；CLOSED 关闭支付单；
 * - 扫 PENDING/PROCESSING 超 3 分钟退款单（含崩溃未发出的退款）：先 queryRefund，查无则以相同
 *   out_refund_no 重试退款，绝不换号重复退款。
 */
@Service
public class PaymentCompensationService implements PaymentCompensationFacade {

    private static final Logger log = LoggerFactory.getLogger(PaymentCompensationService.class);
    private static final int STALE_MINUTES = 3;

    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final PaymentGatewayRouter gatewayRouter;
    private final PaymentNotifyTxService paymentNotifyTxService;
    private final NotifyLogService notifyLogService;
    private final NotifyLogRecorder notifyLogRecorder;
    private final RefundTxService refundTxService;
    private final PaymentRecordTxService paymentRecordTxService;
    private final RefundService refundService;
    private final LatePaymentRefundTrigger latePaymentRefundTrigger;

    public PaymentCompensationService(PaymentRecordMapper paymentRecordMapper, RefundRecordMapper refundRecordMapper,
                                      PaymentGatewayRouter gatewayRouter, PaymentNotifyTxService paymentNotifyTxService,
                                      NotifyLogService notifyLogService, NotifyLogRecorder notifyLogRecorder,
                                      RefundTxService refundTxService, PaymentRecordTxService paymentRecordTxService,
                                      RefundService refundService, LatePaymentRefundTrigger latePaymentRefundTrigger) {
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.gatewayRouter = gatewayRouter;
        this.paymentNotifyTxService = paymentNotifyTxService;
        this.notifyLogService = notifyLogService;
        this.notifyLogRecorder = notifyLogRecorder;
        this.refundTxService = refundTxService;
        this.paymentRecordTxService = paymentRecordTxService;
        this.refundService = refundService;
        this.latePaymentRefundTrigger = latePaymentRefundTrigger;
    }

    @Override
    public int compensateStalePayments(LocalDateTime now) {
        return compensatePendingPayments(now);
    }

    /** 扫描 PAYING 超 3 分钟的支付单主动查单补偿；返回本次推进处理的支付单数量 */
    public int compensatePendingPayments(LocalDateTime now) {
        LocalDateTime cutoff = now.minusMinutes(STALE_MINUTES);
        List<PaymentRecord> pending = paymentRecordMapper.selectList(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getStatus, PaymentStatus.PAYING.name())
                .in(PaymentRecord::getChannel, PaymentChannel.WECHAT_JSAPI.name(),
                        PaymentChannel.WECHAT_APP.name(), PaymentChannel.ALIPAY_APP.name())
                .le(PaymentRecord::getUpdateTime, cutoff));
        int handled = 0;
        for (PaymentRecord payment : pending) {
            try {
                PayGateway gateway = gatewayRouter.gatewayFor(PaymentChannel.valueOf(payment.getChannel()));
                PayOrderQueryResult result = gateway.queryOrder(payment.getOutTradeNo());
                if (result == null) {
                    continue;
                }
                if (result.state() == GatewayTradeState.SUCCESS) {
                    if (result.amount() == null) {
                        throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付查单结果缺少金额");
                    }
                    if (result.transactionId() == null || result.transactionId().isBlank()) {
                        throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付查单结果缺少交易号");
                    }
                    String channel = payment.getChannel();
                    String idempotentKey = "pay:notify:" + channel + ":" + result.transactionId();
                    String summary = "COMPENSATE_PAY;orderNo=" + payment.getOrderNo() + ";outNo="
                            + payment.getOutTradeNo() + ";txn=" + result.transactionId() + ";amount="
                            + PaymentAmounts.scale(result.amount()).toPlainString();
                    NotifyLogService.NotifyLogRecord logRecord = notifyLogRecorder.recordOrGet("PAYMENT",
                            payment.getId(), channel, idempotentKey, summary);
                    if (logRecord.alreadySuccess()) {
                        continue;
                    }
                    try {
                        LocalDateTime time = result.successTime() == null ? now : result.successTime();
                        PaymentNotifyTxService.SettleResult settle = paymentNotifyTxService.settlePaymentSuccess(
                                logRecord.log().getId(), payment.getId(), channel, result.transactionId(),
                                PaymentAmounts.scale(result.amount()), time);
                        if (settle == PaymentNotifyTxService.SettleResult.LATE_PAID) {
                            latePaymentRefundTrigger.trigger(payment);
                        }
                        handled++;
                    } catch (RuntimeException e) {
                        notifyLogService.markFailed(logRecord.log().getId(), RefundService.errorSummary(e));
                        log.warn("compensate payment settle failed paymentNo={} error={}",
                                payment.getPaymentNo(), RefundService.errorSummary(e));
                    }
                } else if (result.state() == GatewayTradeState.CLOSED) {
                    if (paymentRecordTxService.closePayment(payment.getId(), now)) {
                        handled++;
                    }
                }
            } catch (RuntimeException e) {
                log.warn("compensate payment query failed paymentNo={} error={}",
                        payment.getPaymentNo(), RefundService.errorSummary(e));
            }
        }
        return handled;
    }

    /**
     * 兜底补偿：扫描 biz_type=ORDER、status=SUCCESS、线上渠道、不存在任何退款记录，且满足 SQL 严格限定三类安全异常
     * 的支付单：(a) 订单 CANCELLED；(b) 同订单更早成功支付单的重复扣款；(c) REFUNDING + SELF_INSTANT_REFUND
     * 超 2 分钟缓冲且仅一笔成功支付单（整单秒退漏建退款单）。幂等补建 PENDING 自动退款单并按 payment_id 核验上限。
     * 另对“REFUNDING + SELF_INSTANT_REFUND 且 >=2 笔成功支付单且任一支付单缺少足额成功退款”的歧义单只打 ERROR 告警，绝不盲退。
     */
    @Override
    public int compensateLatePaidPaymentsWithoutRefund() {
        alertAmbiguousRefundingOrders();
        List<PaymentRecord> candidates = paymentRecordMapper.selectSuccessOrderPaymentsWithoutRefund();
        int handled = 0;
        for (PaymentRecord payment : candidates) {
            try {
                RefundRecord refund = refundTxService.ensureLatePaymentRefund(payment);
                if (refund == null) {
                    continue;
                }
                if (RefundStatus.PENDING.name().equals(refund.getStatus())) {
                    latePaymentRefundTrigger.trigger(payment);
                }
                handled++;
            } catch (RuntimeException e) {
                log.warn("compensate late paid payment failed paymentNo={} error={}",
                        payment.getPaymentNo(), RefundService.errorSummary(e));
            }
        }
        return handled;
    }

    /** 只读告警：REFUNDING + SELF_INSTANT_REFUND 且存在 >=2 笔成功/已退款支付单，任一支付单缺少足额成功退款（不盲退） */
    private void alertAmbiguousRefundingOrders() {
        List<Long> orderIds;
        try {
            orderIds = paymentRecordMapper.selectAmbiguousRefundingOrderIds();
        } catch (RuntimeException e) {
            log.warn("scan ambiguous refunding orders failed error={}", RefundService.errorSummary(e));
            return;
        }
        for (Long orderId : orderIds) {
            try {
                List<PaymentRecord> payments = paymentRecordMapper.selectSuccessPaymentsByOrder(orderId);
                boolean missingFullRefund = false;
                for (PaymentRecord payment : payments) {
                    boolean fullRefund = payment.getAmount() != null
                            && refundRecordMapper.countFullSuccessRefund(payment.getId(), payment.getAmount()) > 0;
                    if (!fullRefund) {
                        missingFullRefund = true;
                        break;
                    }
                }
                if (missingFullRefund) {
                    log.error("ALERT ambiguous refunding order requires manual intervention orderId={} "
                            + "successPaymentCount={} reason=REFUNDING_SELF_INSTANT_REFUND_MULTI_SUCCESS_PAYMENTS",
                            orderId, payments.size());
                }
            } catch (RuntimeException e) {
                log.warn("ambiguous refunding order check failed orderId={} error={}",
                        orderId, RefundService.errorSummary(e));
            }
        }
    }

    /** 扫描 PENDING/PROCESSING 超 3 分钟的退款单补偿（查单优先，查无则以相同 out_refund_no 重试退款） */
    @Override
    public int compensateStaleRefunds(LocalDateTime now) {
        LocalDateTime cutoff = now.minusMinutes(STALE_MINUTES);
        List<RefundRecord> stale = refundRecordMapper.selectList(new LambdaQueryWrapper<RefundRecord>()
                .in(RefundRecord::getStatus, RefundStatus.PENDING.name(), RefundStatus.PROCESSING.name())
                .le(RefundRecord::getUpdateTime, cutoff));
        int handled = 0;
        for (RefundRecord refund : stale) {
            try {
                if (refund.getChannel() == null || refund.getPaymentId() == null) {
                    continue;
                }
                PayGateway gateway = gatewayRouter.gatewayFor(PaymentChannel.valueOf(refund.getChannel()));
                PaymentRecord payment = paymentRecordMapper.selectById(refund.getPaymentId());
                if (payment == null) {
                    continue;
                }
                PayRefundQueryResult queryResult;
                try {
                    queryResult = gateway.queryRefund(refund.getOutRefundNo(), payment.getOutTradeNo());
                } catch (RuntimeException e) {
                    refundTxService.recordRetryError(refund.getId(), RefundService.errorSummary(e));
                    continue;
                }
                if (queryResult == null) {
                    queryResult = new PayRefundQueryResult(null, refund.getOutRefundNo(),
                            GatewayRefundState.NOT_FOUND, null, null);
                }
                boolean progressed = false;
                switch (queryResult.state()) {
                    case SUCCESS -> {
                        if (queryResult.refundAmount() == null) {
                            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款查单结果缺少金额");
                        }
                        paymentNotifyTxService.settleRefundSuccess(null, refund.getId(), queryResult.refundId(),
                                refund.getOutRefundNo(), PaymentAmounts.scale(queryResult.refundAmount()),
                                queryResult.successTime());
                        progressed = true;
                    }
                    case PROCESSING -> progressed = refundTxService.markProcessing(refund.getId(),
                            queryResult.refundId(), refund.getOutRefundNo());
                    case CLOSED, ABNORMAL -> progressed = refundTxService.markFailed(refund.getId(),
                            "渠道退款查单状态: " + queryResult.state().name());
                    case NOT_FOUND -> {
                        try {
                            PayRefundResult retryResult = gateway.refund(
                                    RefundService.buildRefundCommand(refund, payment));
                            refundService.applyRefundResult(refund.getId(), retryResult);
                            progressed = true;
                        } catch (RuntimeException e) {
                            refundTxService.recordRetryError(refund.getId(), RefundService.errorSummary(e));
                        }
                    }
                    default -> {
                        // 其他状态保持原状等待下次补偿
                    }
                }
                if (progressed) {
                    handled++;
                }
            } catch (RuntimeException e) {
                log.warn("compensate refund failed refundNo={} error={}",
                        refund.getRefundNo(), RefundService.errorSummary(e));
            }
        }
        return handled;
    }
}
