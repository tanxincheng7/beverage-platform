package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 门店线下对公还款回单提交请求 */
public record OfflineRepaymentRequest(
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal amount,
        @NotBlank @Size(max = 64) String requestNo,
        @NotEmpty @Size(max = 9) List<@NotBlank @Size(max = 255) String> receiptUrls,
        @Size(max = 255) String remark) {
}
