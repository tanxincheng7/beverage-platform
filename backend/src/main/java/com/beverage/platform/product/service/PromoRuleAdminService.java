package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.GiftRuleType;
import com.beverage.platform.common.enums.PromoRuleStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.product.dto.PromoRuleSaveRequest;
import com.beverage.platform.product.dto.PromoRuleVo;
import com.beverage.platform.product.entity.PromoGiftRule;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.PromoGiftRuleMapper;

import cn.dev33.satoken.stp.StpUtil;

/**
 * 买赠/满赠规则后台 CRUD（biz_promo_gift_rule；stackable ↔ per_tier 1/0）。
 */
@Service
public class PromoRuleAdminService {

    private final PromoGiftRuleMapper promoGiftRuleMapper;
    private final ProductSkuMapper skuMapper;

    public PromoRuleAdminService(PromoGiftRuleMapper promoGiftRuleMapper, ProductSkuMapper skuMapper) {
        this.promoGiftRuleMapper = promoGiftRuleMapper;
        this.skuMapper = skuMapper;
    }

    public List<PromoRuleVo> list() {
        return promoGiftRuleMapper.selectList(new LambdaQueryWrapper<PromoGiftRule>()
                        .orderByDesc(PromoGiftRule::getPriority).orderByAsc(PromoGiftRule::getId))
                .stream().map(PromoRuleVo::from).toList();
    }

    @Transactional
    public PromoRuleVo create(PromoRuleSaveRequest req) {
        long operator = StpUtil.getLoginIdAsLong();
        PromoGiftRule rule = new PromoGiftRule();
        rule.setId(IdWorker.getId());
        applyFields(rule, req);
        rule.setCreateBy(operator);
        rule.setUpdateBy(operator);
        promoGiftRuleMapper.insert(rule);
        return PromoRuleVo.from(promoGiftRuleMapper.selectById(rule.getId()));
    }

    @Transactional
    public PromoRuleVo update(Long id, PromoRuleSaveRequest req) {
        PromoGiftRule existing = id == null ? null : promoGiftRuleMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ProductErrorCode.PROMO_RULE_NOT_FOUND);
        }
        applyFields(existing, req);
        existing.setUpdateBy(StpUtil.getLoginIdAsLong());
        // 显式全量 set（含 null）：允许清空 maxGiftQty/startTime/endTime/mainSkuId/remark 及切换规则类型，
        // 避免全局 NOT_NULL 策略下 updateById 跳过 null 字段导致旧值残留（对齐 docs/api/product.md 全量更新口径）
        promoGiftRuleMapper.update(null, new LambdaUpdateWrapper<PromoGiftRule>()
                .eq(PromoGiftRule::getId, id)
                .set(PromoGiftRule::getName, existing.getName())
                .set(PromoGiftRule::getRuleType, existing.getRuleType())
                .set(PromoGiftRule::getMainSkuId, existing.getMainSkuId())
                .set(PromoGiftRule::getGiftSkuId, existing.getGiftSkuId())
                .set(PromoGiftRule::getThresholdQty, existing.getThresholdQty())
                .set(PromoGiftRule::getThresholdAmount, existing.getThresholdAmount())
                .set(PromoGiftRule::getGiftQty, existing.getGiftQty())
                .set(PromoGiftRule::getPerTier, existing.getPerTier())
                .set(PromoGiftRule::getMaxGiftQty, existing.getMaxGiftQty())
                .set(PromoGiftRule::getStartTime, existing.getStartTime())
                .set(PromoGiftRule::getEndTime, existing.getEndTime())
                .set(PromoGiftRule::getPriority, existing.getPriority())
                .set(PromoGiftRule::getStatus, existing.getStatus())
                .set(PromoGiftRule::getRemark, existing.getRemark())
                .set(PromoGiftRule::getUpdateBy, existing.getUpdateBy()));
        return PromoRuleVo.from(promoGiftRuleMapper.selectById(id));
    }

    @Transactional
    public int batchDelete(List<Long> ids) {
        List<Long> distinct = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "ids 不能为空");
        }
        return promoGiftRuleMapper.deleteByIds(distinct);
    }

    private void applyFields(PromoGiftRule rule, PromoRuleSaveRequest req) {
        String ruleType = req.ruleType().trim();
        if (!GiftRuleType.BUY_X_GIFT_Y.name().equals(ruleType)
                && !GiftRuleType.FULL_AMOUNT_GIFT.name().equals(ruleType)) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "ruleType 仅支持 BUY_X_GIFT_Y / FULL_AMOUNT_GIFT");
        }
        if (req.giftSkuId() == null || skuMapper.selectById(req.giftSkuId()) == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND, "赠品 SKU 不存在");
        }
        if (req.mainSkuId() != null) {
            if (req.mainSkuId().equals(req.giftSkuId())) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "mainSkuId 不能与 giftSkuId 相同");
            }
            if (skuMapper.selectById(req.mainSkuId()) == null) {
                throw new BizException(ProductErrorCode.SKU_NOT_FOUND, "主品 SKU 不存在");
            }
        }
        int giftQty = req.giftQty() == null ? 1 : req.giftQty();
        if (req.maxGiftQty() != null && req.maxGiftQty() < 1) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "maxGiftQty 必须大于 0");
        }
        Integer thresholdQty = null;
        BigDecimal thresholdAmount = null;
        if (GiftRuleType.BUY_X_GIFT_Y.name().equals(ruleType)) {
            if (req.thresholdQty() == null || req.thresholdQty() < 1) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "thresholdQty 必须大于 0");
            }
            thresholdQty = req.thresholdQty();
        } else {
            BigDecimal amount = req.thresholdAmount();
            if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || amount.scale() > 2) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "thresholdAmount 必须大于 0 且最多两位小数");
            }
            thresholdAmount = amount.setScale(2, RoundingMode.HALF_UP);
        }
        if (req.startTime() != null && req.endTime() != null && req.startTime().isAfter(req.endTime())) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "startTime 不能晚于 endTime");
        }
        PromoRuleStatus status = req.status() == null || req.status().isBlank()
                ? PromoRuleStatus.ENABLED : parseEnum(req.status(), PromoRuleStatus.class);
        boolean stackable = req.stackable() == null || req.stackable();
        rule.setName(req.name().trim());
        rule.setRuleType(ruleType);
        rule.setMainSkuId(req.mainSkuId());
        rule.setGiftSkuId(req.giftSkuId());
        rule.setThresholdQty(thresholdQty);
        rule.setThresholdAmount(thresholdAmount);
        rule.setGiftQty(giftQty);
        rule.setPerTier(stackable ? 1 : 0);
        rule.setMaxGiftQty(req.maxGiftQty());
        rule.setStartTime(req.startTime());
        rule.setEndTime(req.endTime());
        rule.setPriority(req.priority() == null ? 0 : req.priority());
        rule.setStatus(status.name());
        rule.setRemark(req.remark() == null ? null : req.remark().trim());
    }

    private <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "非法的枚举值: " + value);
        }
    }
}
