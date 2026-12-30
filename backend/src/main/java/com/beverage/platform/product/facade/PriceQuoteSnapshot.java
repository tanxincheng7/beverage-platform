package com.beverage.platform.product.facade;

import java.math.BigDecimal;

/**
 * 4 级专属价格计算结果不可变快照（全部由后端重算，不信任前端传入价格）。
 *
 * @param skuId         SKU ID
 * @param skuName       SKU 名称快照
 * @param unitPrice     命中单价（两位小数 HALF_UP）
 * @param priceType     命中价格类型 STORE_SPECIFIC / TIER_REGION / LADDER / BASE
 * @param matchedRuleId 命中的规则行ID（BASE 基础价为 null）
 * @param qty           数量（箱）
 * @param lineAmount    行金额 = unitPrice * qty（HALF_UP 2 位）
 */
public record PriceQuoteSnapshot(
        Long skuId,
        String skuName,
        BigDecimal unitPrice,
        String priceType,
        Long matchedRuleId,
        int qty,
        BigDecimal lineAmount) {
}
