package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;

public record ReorderResultVo(
        List<PriceQuoteSnapshot> items, BigDecimal goodsAmount, List<GiftSnapshot> gifts,
        List<Long> skippedSkuIds, List<Long> cartSkuIds) {
}
