package com.beverage.platform.payment.gateway;

import java.math.BigDecimal;

import com.beverage.platform.common.enums.PaymentChannel;

/** 网关退款命令（同一 outRefundNo 幂等） */
public record PayRefundCommand(
        PaymentChannel channel,
        String outTradeNo,
        String transactionId,
        String outRefundNo,
        BigDecimal totalAmount,
        BigDecimal refundAmount,
        String reason) {
}
