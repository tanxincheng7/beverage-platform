package com.beverage.platform.warehouse.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StockPurchaseInRequest(
        @NotNull(message = "warehouseId 不能为空") Long warehouseId,
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "qty 不能为空") @Min(value = 1, message = "qty 必须大于 0") Integer qty,
        @NotBlank(message = "bizNo 不能为空") @Size(max = 64) String bizNo,
        @Size(max = 255) String remark) {
}
