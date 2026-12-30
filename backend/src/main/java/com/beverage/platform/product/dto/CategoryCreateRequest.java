package com.beverage.platform.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CategoryCreateRequest(
        Long parentId,
        @NotBlank(message = "分类名称不能为空") @Size(max = 64) String name,
        @Size(max = 255) String icon,
        Integer sort) {
}
