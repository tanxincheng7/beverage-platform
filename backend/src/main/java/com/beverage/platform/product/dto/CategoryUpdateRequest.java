package com.beverage.platform.product.dto;

import jakarta.validation.constraints.Size;

public record CategoryUpdateRequest(
        Long parentId,
        @Size(max = 64) String name,
        @Size(max = 255) String icon,
        Integer sort,
        String status) {
}
