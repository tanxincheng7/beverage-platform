package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.product.entity.SkuStorePrice;

/** 单店专属价视图 */
public record StorePriceVo(
        Long id,
        Long skuId,
        Long storeId,
        BigDecimal price,
        LocalDateTime effectiveStart,
        LocalDateTime effectiveEnd,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static StorePriceVo from(SkuStorePrice row) {
        return new StorePriceVo(row.getId(), row.getSkuId(), row.getStoreId(),
                row.getPrice() == null ? null : row.getPrice().setScale(2, java.math.RoundingMode.HALF_UP),
                row.getEffectiveStart(), row.getEffectiveEnd(), row.getStatus(),
                row.getCreateTime(), row.getUpdateTime());
    }
}
