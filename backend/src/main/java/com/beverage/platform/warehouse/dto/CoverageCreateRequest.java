package com.beverage.platform.warehouse.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CoverageCreateRequest(
        @NotBlank(message = "provinceCode 不能为空") @Size(max = 12) String provinceCode,
        @Size(max = 12) String cityCode,
        Integer priority) {
}
