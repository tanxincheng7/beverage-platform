package com.beverage.platform.product.service;

import java.util.List;

import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.AreaRuleType;
import com.beverage.platform.common.enums.AreaTargetType;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.entity.SkuAreaRule;
import com.beverage.platform.product.mapper.SkuAreaRuleMapper;

/**
 * 区域防串货限售判定器（docs/api/product.md §4）：
 * 1) SKU 无任何规则（SKU 级 + 所属 SPU 级并集，status=1）→ 默认允许；
 * 2) 命中任一 DENY → 拒绝（DENY 优先于 ALLOW）；
 * 3) 存在 ALLOW 白名单但未命中任何 ALLOW → 拒绝；否则允许。
 * 规则命中条件：(province_code 空 或等于门店省) 且 (city_code 空 或等于门店市)，空串即通配。
 */
@Component
public class SkuAreaRuleEvaluator {

    private final SkuAreaRuleMapper skuAreaRuleMapper;

    public SkuAreaRuleEvaluator(SkuAreaRuleMapper skuAreaRuleMapper) {
        this.skuAreaRuleMapper = skuAreaRuleMapper;
    }

    public List<SkuAreaRule> loadActiveRules() {
        return skuAreaRuleMapper.selectList(new LambdaQueryWrapper<SkuAreaRule>()
                .eq(SkuAreaRule::getStatus, 1));
    }

    public boolean isAllowedForSale(ProductSku sku, ProductSpu spu, List<SkuAreaRule> activeRules, StoreProfileInfo profile) {
        if (sku == null || profile == null) {
            return false;
        }
        List<SkuAreaRule> related = activeRules.stream()
                .filter(r -> (AreaTargetType.SKU.name().equals(r.getTargetType()) && sku.getId().equals(r.getTargetId()))
                        || (AreaTargetType.SPU.name().equals(r.getTargetType()) && spu != null && spu.getId().equals(r.getTargetId())))
                .toList();
        if (related.isEmpty()) {
            return true;
        }
        for (SkuAreaRule rule : related) {
            if (AreaRuleType.DENY.name().equals(rule.getRuleType()) && matchesRegion(rule, profile)) {
                return false;
            }
        }
        boolean hasAllow = related.stream().anyMatch(r -> AreaRuleType.ALLOW.name().equals(r.getRuleType()));
        if (hasAllow) {
            boolean allowMatched = related.stream()
                    .anyMatch(r -> AreaRuleType.ALLOW.name().equals(r.getRuleType()) && matchesRegion(r, profile));
            if (!allowMatched) {
                return false;
            }
        }
        return true;
    }

    private boolean matchesRegion(SkuAreaRule rule, StoreProfileInfo profile) {
        String ruleProvince = trim(rule.getProvinceCode());
        String ruleCity = trim(rule.getCityCode());
        boolean provinceOk = ruleProvince.isEmpty() || ruleProvince.equals(trim(profile.provinceCode()));
        boolean cityOk = ruleCity.isEmpty() || ruleCity.equals(trim(profile.cityCode()));
        return provinceOk && cityOk;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
