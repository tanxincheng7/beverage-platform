package com.beverage.platform.credit.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 门店线上还款发起请求（金额仅为客户意向，核销以支付回调金额与还款单一致为准） */
public record OnlineRepaymentRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 24) String channel,
        @NotBlank @Size(max = 64) String requestNo,
        @Size(max = 64) String openid) {
}
