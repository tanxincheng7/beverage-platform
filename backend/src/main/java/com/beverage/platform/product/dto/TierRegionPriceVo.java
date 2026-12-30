package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.product.entity.SkuTierRegionPrice;

/** 客户等级/区域价视图 */
public record TierRegionPriceVo(
        Long id,
        Long skuId,
        String customerLevel,
        String provinceCode,
        String cityCode,
        BigDecimal price,
        Integer priority,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static TierRegionPriceVo from(SkuTierRegionPrice row) {
        return new TierRegionPriceVo(row.getId(), row.getSkuId(), row.getCustomerLevel(), row.getProvinceCode(),
                row.getCityCode(),
                row.getPrice() == null ? null : row.getPrice().setScale(2, java.math.RoundingMode.HALF_UP),
                row.getPriority(), row.getStatus(), row.getCreateTime(), row.getUpdateTime());
    }
}
