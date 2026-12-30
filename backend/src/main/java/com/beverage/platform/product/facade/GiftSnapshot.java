package com.beverage.platform.product.facade;

import java.math.BigDecimal;

/**
 * 买赠/满赠赠品快照（供订单明细落库快照）。
 *
 * @param promoRuleId      命中的 biz_promo_gift_rule.id
 * @param ruleType         BUY_X_GIFT_Y / FULL_AMOUNT_GIFT
 * @param triggerThreshold 门槛值（买X送Y为箱数，满额送为金额）
 * @param giftSkuId        赠品 SKU ID
 * @param giftSkuName      赠品 SKU 名称快照
 * @param giftQty          赠品数量（箱/份，已应用叠加与上限）
 * @param giftRefPrice     赠品参考正价（赠品 SKU base_price，两位小数）
 */
public record GiftSnapshot(
        Long promoRuleId,
        String ruleType,
        BigDecimal triggerThreshold,
        Long giftSkuId,
        String giftSkuName,
        int giftQty,
        BigDecimal giftRefPrice) {
}
