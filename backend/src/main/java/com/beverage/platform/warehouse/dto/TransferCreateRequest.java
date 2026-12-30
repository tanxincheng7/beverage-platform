package com.beverage.platform.warehouse.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record TransferCreateRequest(
        @NotNull(message = "fromWarehouseId 不能为空") Long fromWarehouseId,
        @NotNull(message = "toWarehouseId 不能为空") Long toWarehouseId,
        @NotEmpty(message = "items 不能为空") List<@Valid TransferItemRequest> items,
        @Size(max = 255) String remark) {
}
