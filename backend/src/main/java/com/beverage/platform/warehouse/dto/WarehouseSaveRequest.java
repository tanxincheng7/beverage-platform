package com.beverage.platform.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WarehouseSaveRequest(
        @NotBlank(message = "warehouseNo 不能为空") @Size(max = 32) String warehouseNo,
        @NotBlank(message = "仓库名称不能为空") @Size(max = 128) String name,
        @Size(max = 16) String type,
        @Size(max = 12) String provinceCode,
        @Size(max = 12) String cityCode,
        @Size(max = 255) String address,
        @Size(max = 64) String contactName,
        @Size(max = 20) String contactPhone,
        Boolean isDefault,
        Integer sort,
        String status) {
}
