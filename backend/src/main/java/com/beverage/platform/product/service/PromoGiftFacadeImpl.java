package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.GiftRuleType;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.enums.PromoRuleStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.PromoGiftRule;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PromoGiftFacade;
import com.beverage.platform.product.facade.PromoItem;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.PromoGiftRuleMapper;

/**
 * 买赠/满赠计算引擎（docs/api/product.md §7）：
 * - 仅生效 ENABLED 且处于 [start_time, end_time] 时间窗内的规则参与；
 * - per_tier=1（stackable）按门槛倍数叠加，per_tier=0 仅赠一份；max_gift_qty 封顶；
 * - FULL_AMOUNT_GIFT 基数为适用主品实付净额（lineAmount 之和，不含运费）。
 */
@Service
public class PromoGiftFacadeImpl implements PromoGiftFacade {

    private static final Logger log = LoggerFactory.getLogger(PromoGiftFacadeImpl.class);

    private final PromoGiftRuleMapper promoGiftRuleMapper;
    private final ProductSkuMapper skuMapper;

    public PromoGiftFacadeImpl(PromoGiftRuleMapper promoGiftRuleMapper, ProductSkuMapper skuMapper) {
        this.promoGiftRuleMapper = promoGiftRuleMapper;
        this.skuMapper = skuMapper;
    }

    @Override
    public List<GiftSnapshot> calculateGifts(Long storeId, List<PromoItem> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        LocalDateTime now = LocalDateTime.now();
        List<PromoGiftRule> rules = promoGiftRuleMapper.selectList(new LambdaQueryWrapper<PromoGiftRule>()
                .eq(PromoGiftRule::getStatus, PromoRuleStatus.ENABLED.name())
                .and(w -> w.isNull(PromoGiftRule::getStartTime).or().le(PromoGiftRule::getStartTime, now))
                .and(w -> w.isNull(PromoGiftRule::getEndTime).or().ge(PromoGiftRule::getEndTime, now))
                .orderByDesc(PromoGiftRule::getPriority)
                .orderByAsc(PromoGiftRule::getId));

        List<GiftSnapshot> snapshots = new ArrayList<>();
        for (PromoGiftRule rule : rules) {
            List<PromoItem> mains = rule.getMainSkuId() == null ? items
                    : items.stream().filter(i -> rule.getMainSkuId().equals(i.skuId())).toList();
            if (mains.isEmpty()) {
                continue;
            }
            boolean stackable = rule.getPerTier() != null && rule.getPerTier() == 1;
            int zeroOrGiftQty;
            BigDecimal triggerThreshold;
            String ruleType = rule.getRuleType();
            if (GiftRuleType.BUY_X_GIFT_Y.name().equals(ruleType)) {
                if (rule.getThresholdQty() == null || rule.getThresholdQty() < 1
                        || rule.getGiftQty() == null || rule.getGiftQty() < 1) {
                    throw new BizException(ProductErrorCode.INVALID_PARAM, "买X送Y规则配置不合法: " + rule.getId());
                }
                int totalQty = mains.stream().mapToInt(PromoItem::qty).sum();
                if (totalQty < rule.getThresholdQty()) {
                    continue;
                }
                int multiple = totalQty / rule.getThresholdQty();
                zeroOrGiftQty = stackable ? multiple * rule.getGiftQty() : rule.getGiftQty();
                triggerThreshold = BigDecimal.valueOf(rule.getThresholdQty());
            } else if (GiftRuleType.FULL_AMOUNT_GIFT.name().equals(ruleType)) {
                if (rule.getThresholdAmount() == null
                        || rule.getThresholdAmount().compareTo(BigDecimal.ZERO) <= 0
                        || rule.getGiftQty() == null || rule.getGiftQty() < 1) {
                    throw new BizException(ProductErrorCode.INVALID_PARAM, "满额送规则配置不合法: " + rule.getId());
                }
                BigDecimal baseAmount = mains.stream()
                        .map(i -> i.lineAmount() == null ? BigDecimal.ZERO : i.lineAmount())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (baseAmount.compareTo(rule.getThresholdAmount()) < 0) {
                    continue;
                }
                int multiple = baseAmount.divide(rule.getThresholdAmount(), 0, RoundingMode.FLOOR).intValue();
                zeroOrGiftQty = stackable ? multiple * rule.getGiftQty() : rule.getGiftQty();
                triggerThreshold = rule.getThresholdAmount().setScale(2, RoundingMode.HALF_UP);
            } else {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "不支持的买赠规则类型: " + ruleType);
            }
            int giftQty = zeroOrGiftQty;
            if (rule.getMaxGiftQty() != null && rule.getMaxGiftQty() > 0) {
                giftQty = Math.min(giftQty, rule.getMaxGiftQty());
            }
            if (giftQty <= 0) {
                continue;
            }
            ProductSku giftSku = skuMapper.selectById(rule.getGiftSkuId());
            if (giftSku == null || !ProductStatus.ON_SHELF.name().equals(giftSku.getStatus())) {
                log.warn("promo rule skipped, gift sku unavailable ruleId={} giftSkuId={}", rule.getId(), rule.getGiftSkuId());
                continue;
            }
            BigDecimal giftRefPrice = (giftSku.getBasePrice() == null ? BigDecimal.ZERO : giftSku.getBasePrice())
                    .setScale(2, RoundingMode.HALF_UP);
            snapshots.add(new GiftSnapshot(rule.getId(), ruleType, triggerThreshold, giftSku.getId(),
                    giftSku.getName(), giftQty, giftRefPrice));
        }
        return snapshots;
    }
}
