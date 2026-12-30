package com.beverage.platform.payment.gateway;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 网关查单结果（归一化） */
public record PayOrderQueryResult(
        GatewayTradeState state,
        String transactionId,
        BigDecimal amount,
        LocalDateTime successTime) {
}
