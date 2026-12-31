package com.beverage.platform.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 发起线上支付请求：不接收任何金额字段（金额一律取订单应付 total_amount） */
public record PaymentCreateRequest(
        @NotNull Long orderId,
        @NotBlank @Size(max = 24) String channel,
        @Size(max = 64) String openid) {
}
