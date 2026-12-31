package com.beverage.platform.warehouse.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record TransferItemRequest(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "qty 不能为空") @Min(value = 1, message = "qty 必须大于 0") Integer qty) {
}
