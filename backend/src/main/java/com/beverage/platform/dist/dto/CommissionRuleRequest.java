package com.beverage.platform.dist.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 佣金规则新增/修改请求 */
public record CommissionRuleRequest(
        @NotBlank @Size(max = 128) String name,
        @NotBlank @Size(max = 16) String scope,
        Long skuId,
        @NotNull Integer level,
        @NotBlank @Size(max = 32) String ruleType,
        BigDecimal amount,
        BigDecimal rate,
        @Size(max = 16) String clawbackPolicy,
        LocalDateTime effectiveStart,
        LocalDateTime effectiveEnd,
        Integer priority,
        @Size(max = 16) String status,
        @Size(max = 255) String remark) {
}
