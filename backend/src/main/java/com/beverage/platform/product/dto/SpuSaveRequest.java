package com.beverage.platform.product.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SpuSaveRequest(
        @NotNull(message = "categoryId 不能为空") Long categoryId,
        @NotBlank(message = "spuCode 不能为空") @Size(max = 64) String spuCode,
        @NotBlank(message = "商品名称不能为空") @Size(max = 128) String name,
        @Size(max = 64) String brand,
        @Size(max = 16) String unit,
        @Size(max = 128) String spec,
        @Size(max = 255) String mainImage,
        List<String> images,
        String description,
        Integer sort,
        String status) {
}
