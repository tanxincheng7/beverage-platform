package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.alipay.AlipayAppGateway;
import com.beverage.platform.payment.alipay.AlipayNotifyPayload;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.entity.RefundRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.mapper.RefundRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;
import com.beverage.platform.payment.support.PaymentTimes;
import com.beverage.platform.payment.wechat.WechatDecryptedResource;
import com.beverage.platform.payment.wechat.WechatNotifyHeaders;
import com.beverage.platform.payment.wechat.WechatPayV3Gateway;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 渠道回调编排（非事务外层）：验签 → 解密 → 写 biz_notify_log（唯一幂等键）→
 * 事务内金额精确校验 + CAS 入账（PaymentNotifyTxService）。
 */
@Service
public class PaymentNotifyService {

    private final WechatPayV3Gateway wechatGateway;
    private final AlipayAppGateway alipayGateway;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final NotifyLogService notifyLogService;
    private final NotifyLogRecorder notifyLogRecorder;
    private final PaymentNotifyTxService paymentNotifyTxService;
    private final LatePaymentRefundTrigger latePaymentRefundTrigger;
    private final JsonMapper jsonMapper;

    public PaymentNotifyService(WechatPayV3Gateway wechatGateway, AlipayAppGateway alipayGateway,
                                PaymentRecordMapper paymentRecordMapper, RefundRecordMapper refundRecordMapper,
                                NotifyLogService notifyLogService, NotifyLogRecorder notifyLogRecorder,
                                PaymentNotifyTxService paymentNotifyTxService,
                                LatePaymentRefundTrigger latePaymentRefundTrigger, JsonMapper jsonMapper) {
        this.wechatGateway = wechatGateway;
        this.alipayGateway = alipayGateway;
        this.paymentRecordMapper = paymentRecordMapper;
        this.refundRecordMapper = refundRecordMapper;
        this.notifyLogService = notifyLogService;
        this.notifyLogRecorder = notifyLogRecorder;
        this.paymentNotifyTxService = paymentNotifyTxService;
        this.latePaymentRefundTrigger = latePaymentRefundTrigger;
        this.jsonMapper = jsonMapper;
    }

    /** 微信支付结果通知：验签/防重放/解密 → 解密资源 → 幂等入账 */
    public void handleWechatPaymentNotify(WechatNotifyHeaders headers, String rawBody) {
        WechatDecryptedResource resource = wechatGateway.verifyAndDecryptNotify(headers, rawBody);
        if (!"TRANSACTION.SUCCESS".equals(resource.eventType())) {
            return;
        }
        JsonNode node = jsonMapper.readTree(resource.resourceJson());
        if (!wechatGateway.matchesMchid(textOrNull(node, "mchid"))) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调商户号不匹配");
        }
        String outTradeNo = textOrNull(node, "out_trade_no");
        String transactionId = textOrNull(node, "transaction_id");
        String tradeState = textOrNull(node, "trade_state");
        if (!"SUCCESS".equals(tradeState)) {
            return;
        }
        if (outTradeNo == null || transactionId == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "回调缺少商户单号或交易号");
        }
        JsonNode totalNode = node.path("amount").path("total");
        if (!totalNode.isNumber()) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "回调缺少支付金额");
        }
        BigDecimal amount = PaymentAmounts.fromCents(totalNode.asLong());
        PaymentRecord payment = paymentRecordMapper.selectByOutTradeNo(outTradeNo);
        if (payment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        String channel = payment.getChannel();
        if (!PaymentChannel.WECHAT_JSAPI.name().equals(channel) && !PaymentChannel.WECHAT_APP.name().equals(channel)) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "回调渠道与支付单不一致");
        }
        String idempotentKey = "pay:notify:" + channel + ":" + transactionId;
        String summary = summary("WECHAT_PAY", payment.getOrderNo(), outTradeNo, transactionId, amount, "SUCCESS");
        NotifyLogService.NotifyLogRecord log = notifyLogRecorder.recordOrGet("PAYMENT", payment.getId(), channel,
                idempotentKey, summary);
        if (log.alreadySuccess()) {
            return;
        }
        try {
            PaymentNotifyTxService.SettleResult settle = paymentNotifyTxService.settlePaymentSuccess(
                    log.log().getId(), payment.getId(), channel, transactionId, amount, LocalDateTime.now());
            if (settle == PaymentNotifyTxService.SettleResult.LATE_PAID) {
                latePaymentRefundTrigger.trigger(payment);
            }
        } catch (RuntimeException e) {
            notifyLogService.markFailed(log.log().getId(), RefundService.errorSummary(e));
            throw e;
        }
    }

    /** 微信退款结果通知：验签/解密 → SUCCESS/CLOSED/ABNORMAL 处理 */
    public void handleWechatRefundNotify(WechatNotifyHeaders headers, String rawBody) {
        WechatDecryptedResource resource = wechatGateway.verifyAndDecryptNotify(headers, rawBody);
        if (!"REFUND.SUCCESS".equals(resource.eventType()) && !"REFUND.CLOSED".equals(resource.eventType())
                && !"REFUND.ABNORMAL".equals(resource.eventType())) {
            return;
        }
        JsonNode node = jsonMapper.readTree(resource.resourceJson());
        if (!wechatGateway.matchesMchid(textOrNull(node, "mchid"))) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调商户号不匹配");
        }
        String outRefundNo = textOrNull(node, "out_refund_no");
        String refundId = textOrNull(node, "refund_id");
        String refundStatus = textOrNull(node, "refund_status");
        if (outRefundNo == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款回调缺少商户退款单号");
        }
        RefundRecord refund = refundRecordMapper.selectByOutRefundNo(outRefundNo);
        if (refund == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        String channel = refund.getChannel();
        if (channel == null || (!PaymentChannel.WECHAT_JSAPI.name().equals(channel)
                && !PaymentChannel.WECHAT_APP.name().equals(channel))) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款回调渠道与退款单不一致");
        }
        JsonNode refundNode = node.path("amount").path("refund");
        BigDecimal amount = refundNode.isNumber() ? PaymentAmounts.fromCents(refundNode.asLong()) : null;
        if ("SUCCESS".equals(refundStatus) && amount == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "退款回调缺少退款金额");
        }
        String idempotentKey = "pay:notify:" + channel + ":refund:" + outRefundNo;
        String summary = summary("WECHAT_REFUND", refund.getOrderNo(), outRefundNo, refundId, amount,
                refundStatus == null ? "-" : refundStatus);
        NotifyLogService.NotifyLogRecord log = notifyLogRecorder.recordOrGet("REFUND", refund.getId(), channel,
                idempotentKey, summary);
        if (log.alreadySuccess()) {
            return;
        }
        try {
            if ("SUCCESS".equals(refundStatus)) {
                LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "success_time"));
                paymentNotifyTxService.settleRefundSuccess(log.log().getId(), refund.getId(), refundId, outRefundNo,
                        amount, successTime);
            } else if ("CLOSED".equals(refundStatus) || "ABNORMAL".equals(refundStatus)) {
                paymentNotifyTxService.settleRefundFailed(log.log().getId(), refund.getId(),
                        "渠道退款回调状态: " + refundStatus);
            } else {
                throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "未知退款回调状态");
            }
        } catch (RuntimeException e) {
            notifyLogService.markFailed(log.log().getId(), RefundService.errorSummary(e));
            throw e;
        }
    }

    /** 支付宝异步通知：RSA2 验签 → 金额精确校验 → 幂等入账 */
    public void handleAlipayNotify(java.util.Map<String, String> params) {
        AlipayNotifyPayload payload = alipayGateway.verifyNotify(params);
        if (!"TRADE_SUCCESS".equals(payload.tradeStatus()) && !"TRADE_FINISHED".equals(payload.tradeStatus())) {
            return;
        }
        if (payload.outTradeNo() == null || payload.tradeNo() == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付宝回调缺少单号");
        }
        PaymentRecord payment = paymentRecordMapper.selectByOutTradeNo(payload.outTradeNo());
        if (payment == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        String channel = payment.getChannel();
        if (!PaymentChannel.ALIPAY_APP.name().equals(channel)) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "回调渠道与支付单不一致");
        }
        String idempotentKey = "pay:notify:" + channel + ":" + payload.tradeNo();
        String summary = summary("ALIPAY", payment.getOrderNo(), payload.outTradeNo(), payload.tradeNo(),
                payload.totalAmount(), payload.tradeStatus());
        NotifyLogService.NotifyLogRecord log = notifyLogRecorder.recordOrGet("PAYMENT", payment.getId(), channel,
                idempotentKey, summary);
        if (log.alreadySuccess()) {
            return;
        }
        try {
            PaymentNotifyTxService.SettleResult settle = paymentNotifyTxService.settlePaymentSuccess(
                    log.log().getId(), payment.getId(), channel, payload.tradeNo(), payload.totalAmount(),
                    LocalDateTime.now());
            if (settle == PaymentNotifyTxService.SettleResult.LATE_PAID) {
                latePaymentRefundTrigger.trigger(payment);
            }
        } catch (RuntimeException e) {
            notifyLogService.markFailed(log.log().getId(), RefundService.errorSummary(e));
            throw e;
        }
    }

    private static String summary(String kind, String orderNo, String outNo, String txnId, BigDecimal amount,
                                  String result) {
        return kind + ";orderNo=" + safe(orderNo) + ";outNo=" + safe(outNo) + ";txn=" + safe(txnId)
                + ";amount=" + (amount == null ? "-" : amount.toPlainString()) + ";result=" + safe(result);
    }

    private static String safe(String value) {
        return value == null ? "-" : value;
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isEmpty() ? null : text;
    }
}
