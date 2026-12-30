package com.beverage.platform.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record AreaRuleCreateRequest(
        String targetType,
        @NotNull(message = "targetId 不能为空") Long targetId,
        @NotBlank(message = "ruleType 不能为空") String ruleType,
        String provinceCode,
        String cityCode) {
}
