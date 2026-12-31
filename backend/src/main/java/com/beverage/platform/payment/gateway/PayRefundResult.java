package com.beverage.platform.payment.gateway;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 网关退款结果 */
public record PayRefundResult(
        String refundId,
        String outRefundNo,
        GatewayRefundState state,
        BigDecimal refundAmount,
        LocalDateTime successTime) {
}
