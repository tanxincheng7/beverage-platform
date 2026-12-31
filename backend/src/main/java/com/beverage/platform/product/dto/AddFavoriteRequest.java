package com.beverage.platform.product.dto;

import jakarta.validation.constraints.NotNull;

public record AddFavoriteRequest(
        @NotNull(message = "skuId 不能为空") Long skuId) {
}
