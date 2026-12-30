package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PromoRuleSaveRequest(
        @NotBlank(message = "规则名称不能为空") @Size(max = 128) String name,
        @NotBlank(message = "ruleType 不能为空") String ruleType,
        Long mainSkuId,
        @NotNull(message = "giftSkuId 不能为空") Long giftSkuId,
        Integer thresholdQty,
        BigDecimal thresholdAmount,
        @Min(value = 1, message = "giftQty 必须大于 0") Integer giftQty,
        Boolean stackable,
        @Min(value = 1, message = "maxGiftQty 必须大于 0") Integer maxGiftQty,
        LocalDateTime startTime,
        LocalDateTime endTime,
        Integer priority,
        String status,
        @Size(max = 255) String remark) {
}
