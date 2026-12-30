package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.PriceType;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.enums.PromoRuleStatus;
import com.beverage.platform.common.enums.StoreAuthStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.entity.PromoGiftRule;
import com.beverage.platform.product.entity.SkuAreaRule;
import com.beverage.platform.product.entity.SkuLadderPrice;
import com.beverage.platform.product.entity.SkuStorePrice;
import com.beverage.platform.product.entity.SkuTierRegionPrice;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.facade.ProductPricingFacade;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;
import com.beverage.platform.product.mapper.PromoGiftRuleMapper;
import com.beverage.platform.product.mapper.SkuLadderPriceMapper;
import com.beverage.platform.product.mapper.SkuStorePriceMapper;
import com.beverage.platform.product.mapper.SkuTierRegionPriceMapper;

/**
 * 4 级专属价格责任链 + 购买规则（MOQ/混批/区域/赠品不可单卖）引擎。
 * 优先级：STORE_SPECIFIC > TIER_REGION > LADDER > BASE（docs/api/product.md §5/§6）。
 */
@Service
public class ProductPricingFacadeImpl implements ProductPricingFacade {

    private final ProductSkuMapper skuMapper;
    private final ProductSpuMapper spuMapper;
    private final SkuStorePriceMapper storePriceMapper;
    private final SkuTierRegionPriceMapper tierRegionPriceMapper;
    private final SkuLadderPriceMapper ladderPriceMapper;
    private final PromoGiftRuleMapper promoGiftRuleMapper;
    private final StoreProfileProvider storeProfileProvider;
    private final SkuAreaRuleEvaluator areaRuleEvaluator;

    public ProductPricingFacadeImpl(ProductSkuMapper skuMapper,
                                    ProductSpuMapper spuMapper,
                                    SkuStorePriceMapper storePriceMapper,
                                    SkuTierRegionPriceMapper tierRegionPriceMapper,
                                    SkuLadderPriceMapper ladderPriceMapper,
                                    PromoGiftRuleMapper promoGiftRuleMapper,
                                    StoreProfileProvider storeProfileProvider,
                                    SkuAreaRuleEvaluator areaRuleEvaluator) {
        this.skuMapper = skuMapper;
        this.spuMapper = spuMapper;
        this.storePriceMapper = storePriceMapper;
        this.tierRegionPriceMapper = tierRegionPriceMapper;
        this.ladderPriceMapper = ladderPriceMapper;
        this.promoGiftRuleMapper = promoGiftRuleMapper;
        this.storeProfileProvider = storeProfileProvider;
        this.areaRuleEvaluator = areaRuleEvaluator;
    }

    private record SkuBundle(ProductSku sku, ProductSpu spu) {
    }

    private record TierPick(SkuTierRegionPrice row, int rank, int priority) {
    }

    @Override
    public PriceQuoteSnapshot calculatePrice(Long storeId, Long skuId, int qty) {
        if (qty <= 0) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "qty 必须大于 0");
        }
        StoreProfileInfo profile = requireProfile(storeId);
        SkuBundle bundle = requireOnShelfSku(skuId);
        ProductSku sku = bundle.sku();

        BigDecimal unitPrice;
        String priceType;
        Long matchedRuleId = null;

        SkuStorePrice storePrice = findStoreSpecificPrice(storeId, skuId);
        if (storePrice != null) {
            unitPrice = storePrice.getPrice();
            priceType = PriceType.STORE_SPECIFIC.name();
            matchedRuleId = storePrice.getId();
        } else {
            TierPick tierPick = pickTierRegionPrice(skuId, profile);
            if (tierPick != null) {
                unitPrice = tierPick.row().getPrice();
                priceType = PriceType.TIER_REGION.name();
                matchedRuleId = tierPick.row().getId();
            } else {
                SkuLadderPrice ladder = ladderPriceMapper.selectOne(new LambdaQueryWrapper<SkuLadderPrice>()
                        .eq(SkuLadderPrice::getSkuId, skuId)
                        .eq(SkuLadderPrice::getStatus, 1)
                        .le(SkuLadderPrice::getMinQty, qty)
                        .and(w -> w.isNull(SkuLadderPrice::getMaxQty).or().ge(SkuLadderPrice::getMaxQty, qty))
                        .orderByDesc(SkuLadderPrice::getMinQty)
                        .orderByAsc(SkuLadderPrice::getId)
                        .last("LIMIT 1"));
                if (ladder != null) {
                    unitPrice = ladder.getPrice();
                    priceType = PriceType.LADDER.name();
                    matchedRuleId = ladder.getId();
                } else {
                    unitPrice = sku.getBasePrice();
                    priceType = PriceType.BASE.name();
                    matchedRuleId = null;
                }
            }
        }
        BigDecimal scaledUnitPrice = unitPrice.setScale(2, RoundingMode.HALF_UP);
        BigDecimal lineAmount = scaledUnitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
        return new PriceQuoteSnapshot(skuId, sku.getName(), scaledUnitPrice, priceType, matchedRuleId, qty, lineAmount);
    }

    @Override
    public List<PriceQuoteSnapshot> calculatePrices(Long storeId, List<PurchaseItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "商品明细不能为空");
        }
        List<PriceQuoteSnapshot> result = new ArrayList<>();
        for (PurchaseItem item : items) {
            if (item == null || item.skuId() == null || item.qty() == null) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "商品明细不完整");
            }
            result.add(calculatePrice(storeId, item.skuId(), item.qty()));
        }
        return result;
    }

    @Override
    public void validatePurchaseRules(Long storeId, List<PurchaseItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "商品明细不能为空");
        }
        StoreProfileInfo profile = requireProfile(storeId);
        Map<Long, Integer> merged = mergeItems(items);
        List<SkuAreaRule> activeRules = areaRuleEvaluator.loadActiveRules();
        Map<String, Integer> mixGroupQty = new LinkedHashMap<>();
        Map<String, Integer> mixGroupRequired = new LinkedHashMap<>();

        for (Map.Entry<Long, Integer> entry : merged.entrySet()) {
            Long skuId = entry.getKey();
            int qty = entry.getValue();
            SkuBundle bundle = requireOnShelfSku(skuId);
            ProductSku sku = bundle.sku();
            if (isGiftOnlySku(skuId)) {
                throw new BizException(ProductErrorCode.GIFT_NOT_SELLABLE);
            }
            if (!areaRuleEvaluator.isAllowedForSale(sku, bundle.spu(), activeRules, profile)) {
                throw new BizException(ProductErrorCode.AREA_NOT_ALLOWED);
            }
            int moq = sku.getMoq() == null || sku.getMoq() < 1 ? 1 : sku.getMoq();
            String mixGroup = sku.getMixGroup() == null ? "" : sku.getMixGroup().trim();
            if (mixGroup.isEmpty()) {
                if (qty < moq) {
                    throw new BizException(ProductErrorCode.MOQ_NOT_MET);
                }
            } else {
                mixGroupQty.merge(mixGroup, qty, Integer::sum);
                mixGroupRequired.merge(mixGroup, moq, Math::max);
            }
        }
        for (Map.Entry<String, Integer> group : mixGroupQty.entrySet()) {
            int required = mixGroupRequired.getOrDefault(group.getKey(), 1);
            if (group.getValue() < required) {
                throw new BizException(ProductErrorCode.MIX_RULE_NOT_MET);
            }
        }
    }

    private Map<Long, Integer> mergeItems(List<PurchaseItem> items) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (PurchaseItem item : items) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "商品明细不合法");
            }
            merged.merge(item.skuId(), item.qty(), Integer::sum);
        }
        return merged;
    }

    private boolean isGiftOnlySku(Long skuId) {
        Long count = promoGiftRuleMapper.selectCount(new LambdaQueryWrapper<PromoGiftRule>()
                .eq(PromoGiftRule::getStatus, PromoRuleStatus.ENABLED.name())
                .eq(PromoGiftRule::getGiftSkuId, skuId));
        return count != null && count > 0;
    }

    private SkuStorePrice findStoreSpecificPrice(Long storeId, Long skuId) {
        LocalDateTime now = LocalDateTime.now();
        return storePriceMapper.selectOne(new LambdaQueryWrapper<SkuStorePrice>()
                .eq(SkuStorePrice::getSkuId, skuId)
                .eq(SkuStorePrice::getStoreId, storeId)
                .eq(SkuStorePrice::getStatus, 1)
                .and(w -> w.isNull(SkuStorePrice::getEffectiveStart).or().le(SkuStorePrice::getEffectiveStart, now))
                .and(w -> w.isNull(SkuStorePrice::getEffectiveEnd).or().ge(SkuStorePrice::getEffectiveEnd, now))
                .last("LIMIT 1"));
    }

    private TierPick pickTierRegionPrice(Long skuId, StoreProfileInfo profile) {
        List<SkuTierRegionPrice> rows = tierRegionPriceMapper.selectList(new LambdaQueryWrapper<SkuTierRegionPrice>()
                .eq(SkuTierRegionPrice::getSkuId, skuId)
                .eq(SkuTierRegionPrice::getStatus, 1));
        String storeLevel = trim(profile.customerLevel());
        String storeProvince = trim(profile.provinceCode());
        String storeCity = trim(profile.cityCode());
        TierPick best = null;
        for (SkuTierRegionPrice row : rows) {
            String level = trim(row.getCustomerLevel());
            String province = trim(row.getProvinceCode());
            String city = trim(row.getCityCode());
            boolean hasLevel = !level.isEmpty();
            boolean hasProvince = !province.isEmpty();
            boolean hasCity = !city.isEmpty();
            if (hasLevel && !level.equals(storeLevel)) {
                continue;
            }
            if (hasProvince && !province.equals(storeProvince)) {
                continue;
            }
            if (hasCity && !city.equals(storeCity)) {
                continue;
            }
            int rank;
            if (hasLevel && hasCity) {
                rank = 1;
            } else if (hasLevel && hasProvince) {
                rank = 2;
            } else if (hasLevel) {
                rank = 3;
            } else if (hasCity) {
                rank = 4;
            } else if (hasProvince) {
                rank = 5;
            } else {
                rank = 6;
            }
            int priority = row.getPriority() == null ? 0 : row.getPriority();
            if (best == null || rank < best.rank()
                    || (rank == best.rank() && (priority > best.priority()
                        || (priority == best.priority() && row.getId() < best.row().getId())))) {
                best = new TierPick(row, rank, priority);
            }
        }
        return best;
    }

    private SkuBundle requireOnShelfSku(Long skuId) {
        ProductSku sku = skuId == null ? null : skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
        ProductSpu spu = spuMapper.selectById(sku.getSpuId());
        if (spu == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
        if (!ProductStatus.ON_SHELF.name().equals(sku.getStatus())
                || !ProductStatus.ON_SHELF.name().equals(spu.getStatus())) {
            throw new BizException(ProductErrorCode.SKU_OFF_SHELF);
        }
        return new SkuBundle(sku, spu);
    }

    private StoreProfileInfo requireProfile(Long storeId) {
        StoreProfileInfo profile = storeId == null ? null : storeProfileProvider.getStoreProfile(storeId);
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        // 防扒价兜底：Facade 调用方（order/sfa 等）不允许绕过门店认证直接取价/校验
        if (!StoreAuthStatus.APPROVED.name().equals(profile.authStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        return profile;
    }

    private String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
