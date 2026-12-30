package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotNull;

public record ReassignWarehouseRequest(
        @NotNull(message = "warehouseId 不能为空") Long warehouseId) {
}
