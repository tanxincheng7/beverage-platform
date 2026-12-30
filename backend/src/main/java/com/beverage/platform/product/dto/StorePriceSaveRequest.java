package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import jakarta.validation.constraints.NotNull;

/** 单店专属价（biz_sku_store_price）新增/更新请求；价格 > 0 且最多两位小数由服务端统一校验（422 PRODUCT_422_005） */
public record StorePriceSaveRequest(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "storeId 不能为空") Long storeId,
        @NotNull(message = "price 不能为空") BigDecimal price,
        LocalDateTime effectiveStart,
        LocalDateTime effectiveEnd,
        Integer status) {
}
