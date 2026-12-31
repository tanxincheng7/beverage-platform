package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 仓库收货分流入库单行处置选择 */
public record ReturnDisposeItem(
        @NotNull Long returnItemId,
        @NotBlank @Size(max = 20) String disposeType) {
}
