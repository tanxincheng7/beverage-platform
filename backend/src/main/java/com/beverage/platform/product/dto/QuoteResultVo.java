package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;

/**
 * 报价预览结果：全部金额由后端重算。
 */
public record QuoteResultVo(
        List<PriceQuoteSnapshot> items,
        BigDecimal goodsAmount,
        BigDecimal totalAmount,
        List<GiftSnapshot> gifts) {
}
