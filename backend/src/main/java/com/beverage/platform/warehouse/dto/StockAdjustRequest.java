package com.beverage.platform.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StockAdjustRequest(
        @NotNull(message = "warehouseId 不能为空") Long warehouseId,
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "deltaQty 不能为空") Integer deltaQty,
        @NotBlank(message = "bizNo 不能为空") @Size(max = 64) String bizNo,
        @Size(max = 255) String remark) {
}
