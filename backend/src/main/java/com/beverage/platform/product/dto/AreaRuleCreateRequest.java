package com.beverage.platform.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AreaRuleCreateRequest(
        @Size(max = 8) String targetType,
        @NotNull(message = "targetId 不能为空") Long targetId,
        @NotBlank(message = "ruleType 不能为空") @Size(max = 8) String ruleType,
        @Size(max = 12) String provinceCode,
        @Size(max = 12) String cityCode) {
}
