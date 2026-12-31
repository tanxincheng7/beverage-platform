package com.beverage.platform.credit.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 后台调整授信总额度请求（requestNo 为账本幂等键 credit:adjust:{requestNo}，仅允许字母数字下划线连字符避免命名空间冲突） */
public record AdjustCreditLimitRequest(
        @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal totalCredit,
        @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9_-]+") String requestNo,
        @Size(max = 255) String remark) {
}
