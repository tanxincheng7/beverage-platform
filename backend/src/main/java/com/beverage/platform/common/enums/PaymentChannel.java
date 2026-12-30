package com.beverage.platform.common.enums;

/**
 * 支付渠道（biz_payment_record.channel）：仅真实资金渠道。
 * 注意：CREDIT 不是支付渠道，仅作为订单结算标识（biz_order.pay_channel / settlement_type = CREDIT），
 * 严禁写入 biz_payment_record.channel（赊销不产生资金支付单）。
 */
public enum PaymentChannel {
    WECHAT_JSAPI,
    WECHAT_APP,
    ALIPAY_APP,
    OFFLINE_TRANSFER;
}
