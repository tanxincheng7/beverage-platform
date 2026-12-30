package com.beverage.platform.product.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotNull;

/** 整箱阶梯价（biz_sku_ladder_price）新增/更新请求 */
public record LadderPriceSaveRequest(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "minQty 不能为空") Integer minQty,
        Integer maxQty,
        @NotNull(message = "price 不能为空") BigDecimal price,
        Integer status) {
}
