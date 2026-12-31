package com.beverage.platform.payment.gateway;

import java.math.BigDecimal;

import com.beverage.platform.common.enums.PaymentChannel;

/** 网关下单命令（金额来自后端支付单，拒绝前端金额） */
public record PayCreateCommand(
        PaymentChannel channel,
        String outTradeNo,
        BigDecimal amount,
        String description,
        String openid) {
}
