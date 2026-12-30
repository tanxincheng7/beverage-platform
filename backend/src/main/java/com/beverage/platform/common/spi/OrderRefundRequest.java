package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 线上支付订单自助秒退后待触发原路退款请求。
 */
public record OrderRefundRequest(
        Long orderId,
        String orderNo,
        String refundBizNo,
        BigDecimal amount,
        String payChannel,
        String reason) {
}
