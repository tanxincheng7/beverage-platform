package com.beverage.platform.product.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 客户等级/区域价（biz_sku_tier_region_price）新增/更新请求 */
public record TierRegionPriceSaveRequest(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @Size(max = 32) String customerLevel,
        @Size(max = 12) String provinceCode,
        @Size(max = 12) String cityCode,
        @NotNull(message = "price 不能为空") BigDecimal price,
        Integer priority,
        Integer status) {
}
