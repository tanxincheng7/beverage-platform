package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.product.entity.PromoGiftRule;

public record PromoRuleVo(
        Long id, String name, String ruleType, Long mainSkuId, Long giftSkuId, Integer thresholdQty,
        BigDecimal thresholdAmount, Integer giftQty, boolean stackable, Integer maxGiftQty,
        LocalDateTime startTime, LocalDateTime endTime, Integer priority, String status, String remark,
        LocalDateTime createTime, LocalDateTime updateTime) {

    public static PromoRuleVo from(PromoGiftRule r) {
        return new PromoRuleVo(r.getId(), r.getName(), r.getRuleType(), r.getMainSkuId(), r.getGiftSkuId(),
                r.getThresholdQty(), r.getThresholdAmount(), r.getGiftQty(),
                r.getPerTier() != null && r.getPerTier() == 1, r.getMaxGiftQty(),
                r.getStartTime(), r.getEndTime(), r.getPriority(), r.getStatus(), r.getRemark(),
                r.getCreateTime(), r.getUpdateTime());
    }
}
