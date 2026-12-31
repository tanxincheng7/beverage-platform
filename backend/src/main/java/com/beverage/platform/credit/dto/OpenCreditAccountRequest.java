package com.beverage.platform.credit.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 后台开立授信账户请求 */
public record OpenCreditAccountRequest(
        @NotNull Long storeId,
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal totalCredit,
        @Size(max = 255) String remark) {
}
