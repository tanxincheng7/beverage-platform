package com.beverage.platform.payment.alipay;

import java.math.BigDecimal;

/** 支付宝异步通知验签后的关键字段 */
public record AlipayNotifyPayload(
        String appId,
        String outTradeNo,
        String tradeNo,
        String tradeStatus,
        BigDecimal totalAmount) {
}
