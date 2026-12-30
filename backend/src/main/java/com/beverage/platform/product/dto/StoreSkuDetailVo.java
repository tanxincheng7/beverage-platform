package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 门店端商品详情（未认证门店所有价格字段为 null）。
 */
public record StoreSkuDetailVo(
        Long skuId,
        Long spuId,
        String skuCode,
        String skuName,
        String spuName,
        String brand,
        Long categoryId,
        String flavor,
        String spec,
        Integer boxQty,
        String mainImage,
        String description,
        Integer moq,
        String mixGroup,
        String unit,
        String status,
        BigDecimal basePrice,
        BigDecimal storeSpecificPrice,
        List<LadderPriceVo> ladderPrices,
        boolean wholesalePriceVisible) {
}
