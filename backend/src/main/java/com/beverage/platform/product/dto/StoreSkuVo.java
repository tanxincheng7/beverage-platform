package com.beverage.platform.product.dto;

import java.math.BigDecimal;

/**
 * 门店端商品列表项（未认证门店 basePrice 为 null）。
 */
public record StoreSkuVo(
        Long skuId,
        Long spuId,
        String skuCode,
        String skuName,
        String spuName,
        Long categoryId,
        String flavor,
        String spec,
        Integer boxQty,
        String mainImage,
        Integer moq,
        String mixGroup,
        BigDecimal basePrice,
        boolean wholesalePriceVisible) {
}
