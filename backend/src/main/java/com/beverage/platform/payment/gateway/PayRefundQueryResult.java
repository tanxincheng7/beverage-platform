package com.beverage.platform.payment.gateway;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 网关退款查单结果 */
public record PayRefundQueryResult(
        String refundId,
        String outRefundNo,
        GatewayRefundState state,
        BigDecimal refundAmount,
        LocalDateTime successTime) {
}
