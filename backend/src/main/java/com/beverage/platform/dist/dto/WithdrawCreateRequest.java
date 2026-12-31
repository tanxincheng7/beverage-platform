package com.beverage.platform.dist.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 提交提现申请请求 */
public record WithdrawCreateRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 64) String bankAccountName,
        @NotBlank @Size(max = 64) String bankName,
        @NotBlank @Size(max = 64) String bankCardNo,
        @NotBlank @Size(max = 64) String requestNo) {
}
