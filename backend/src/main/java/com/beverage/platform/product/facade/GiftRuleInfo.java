package com.beverage.platform.product.facade;

import java.math.BigDecimal;

/**
 * 买赠规则只读快照（供订单售后累计差分计算使用，避免订单模块直接访问 product mapper/entity）。
 */
public record GiftRuleInfo(
        Long ruleId,
        String ruleType,
        Long mainSkuId,
        Integer thresholdQty,
        BigDecimal thresholdAmount,
        Integer giftQty,
        Integer perTier,
        Integer maxGiftQty) {
}
