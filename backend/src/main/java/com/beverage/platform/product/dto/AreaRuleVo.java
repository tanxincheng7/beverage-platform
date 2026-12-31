package com.beverage.platform.product.dto;

import java.time.LocalDateTime;

import com.beverage.platform.product.entity.SkuAreaRule;

public record AreaRuleVo(
        Long id, String targetType, Long targetId, String ruleType, String provinceCode, String cityCode,
        Integer status, LocalDateTime createTime) {

    public static AreaRuleVo from(SkuAreaRule r) {
        return new AreaRuleVo(r.getId(), r.getTargetType(), r.getTargetId(), r.getRuleType(), r.getProvinceCode(),
                r.getCityCode(), r.getStatus(), r.getCreateTime());
    }
}
