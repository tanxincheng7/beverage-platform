package com.beverage.platform.dist.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.dist.entity.DistCommissionRule;

/** 佣金规则视图 */
public record CommissionRuleVo(
        Long id,
        String name,
        String scope,
        Long skuId,
        Integer level,
        String ruleType,
        BigDecimal amount,
        BigDecimal rate,
        String clawbackPolicy,
        LocalDateTime effectiveStart,
        LocalDateTime effectiveEnd,
        Integer priority,
        String status,
        String remark,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static CommissionRuleVo from(DistCommissionRule r) {
        return new CommissionRuleVo(r.getId(), r.getName(), r.getScope(), r.getSkuId(), r.getLevel(),
                r.getRuleType(), r.getAmount(), r.getRate(), r.getClawbackPolicy(), r.getEffectiveStart(),
                r.getEffectiveEnd(), r.getPriority(), r.getStatus(), r.getRemark(), r.getCreateTime(),
                r.getUpdateTime());
    }
}
