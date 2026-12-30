package com.beverage.platform.product.service;

import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.AreaRuleType;
import com.beverage.platform.common.enums.AreaTargetType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.product.dto.AreaRuleCreateRequest;
import com.beverage.platform.product.dto.AreaRuleVo;
import com.beverage.platform.product.entity.SkuAreaRule;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;
import com.beverage.platform.product.mapper.SkuAreaRuleMapper;

import cn.dev33.satoken.stp.StpUtil;

/**
 * 区域限售规则后台管理（biz_sku_area_rule，ALLOW/DENY）。
 */
@Service
public class AreaRuleAdminService {

    private final SkuAreaRuleMapper areaRuleMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSpuMapper spuMapper;

    public AreaRuleAdminService(SkuAreaRuleMapper areaRuleMapper,
                                ProductSkuMapper skuMapper,
                                ProductSpuMapper spuMapper) {
        this.areaRuleMapper = areaRuleMapper;
        this.skuMapper = skuMapper;
        this.spuMapper = spuMapper;
    }

    public List<AreaRuleVo> list(String targetType, Long targetId) {
        LambdaQueryWrapper<SkuAreaRule> wrapper = new LambdaQueryWrapper<>();
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(SkuAreaRule::getTargetType, parseEnum(targetType, AreaTargetType.class).name());
        }
        if (targetId != null) {
            wrapper.eq(SkuAreaRule::getTargetId, targetId);
        }
        wrapper.orderByDesc(SkuAreaRule::getId);
        return areaRuleMapper.selectList(wrapper).stream().map(AreaRuleVo::from).toList();
    }

    @Transactional
    public AreaRuleVo create(AreaRuleCreateRequest req) {
        AreaTargetType targetType = req.targetType() == null || req.targetType().isBlank()
                ? AreaTargetType.SKU : parseEnum(req.targetType(), AreaTargetType.class);
        validateTarget(targetType, req.targetId());
        AreaRuleType ruleType = parseEnum(req.ruleType(), AreaRuleType.class);
        SkuAreaRule rule = new SkuAreaRule();
        rule.setId(IdWorker.getId());
        rule.setTargetType(targetType.name());
        rule.setTargetId(req.targetId());
        rule.setRuleType(ruleType.name());
        rule.setProvinceCode(trimToEmpty(req.provinceCode()));
        rule.setCityCode(trimToEmpty(req.cityCode()));
        rule.setStatus(1);
        rule.setCreateBy(StpUtil.getLoginIdAsLong());
        rule.setUpdateBy(StpUtil.getLoginIdAsLong());
        areaRuleMapper.insert(rule);
        return AreaRuleVo.from(areaRuleMapper.selectById(rule.getId()));
    }

    @Transactional
    public int batchDelete(List<Long> ids) {
        List<Long> distinct = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "ids 不能为空");
        }
        return areaRuleMapper.deleteByIds(distinct);
    }

    private void validateTarget(AreaTargetType targetType, Long targetId) {
        if (targetId == null) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "targetId 不能为空");
        }
        Object target = targetType == AreaTargetType.SKU ? skuMapper.selectById(targetId) : spuMapper.selectById(targetId);
        if (target == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "非法的枚举值: " + value);
        }
    }
}
