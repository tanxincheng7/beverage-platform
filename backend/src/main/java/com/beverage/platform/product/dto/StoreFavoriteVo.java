package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record StoreFavoriteVo(
        Long favoriteId,
        Long skuId,
        String skuName,
        BigDecimal basePrice,
        Integer freqCount,
        LocalDateTime lastOrderTime,
        LocalDateTime createTime) {
}
