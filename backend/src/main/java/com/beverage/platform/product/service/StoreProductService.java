package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.CategoryStatus;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.policy.WholesalePricePolicy;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.product.dto.CategoryVo;
import com.beverage.platform.product.dto.LadderPriceVo;
import com.beverage.platform.product.dto.QuoteRequest;
import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuDetailVo;
import com.beverage.platform.product.dto.StoreSkuVo;
import com.beverage.platform.product.entity.Category;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.entity.SkuAreaRule;
import com.beverage.platform.product.entity.SkuLadderPrice;
import com.beverage.platform.product.entity.SkuStorePrice;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.facade.ProductPricingFacade;
import com.beverage.platform.product.facade.PromoGiftFacade;
import com.beverage.platform.product.facade.PromoItem;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.product.mapper.CategoryMapper;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;
import com.beverage.platform.product.mapper.SkuLadderPriceMapper;
import com.beverage.platform.product.mapper.SkuStorePriceMapper;

/**
 * 门店端商品浏览（ON_SHELF + 区域防串货 + 防扒价脱敏）与报价预览。
 */
@Service
public class StoreProductService {

    private final StoreContextProvider storeContextProvider;
    private final StoreProfileProvider storeProfileProvider;
    private final SkuAreaRuleEvaluator areaRuleEvaluator;
    private final ProductSpuMapper spuMapper;
    private final ProductSkuMapper skuMapper;
    private final SkuStorePriceMapper storePriceMapper;
    private final SkuLadderPriceMapper ladderPriceMapper;
    private final ProductPricingFacade pricingFacade;
    private final PromoGiftFacade promoGiftFacade;
    private final CategoryMapper categoryMapper;

    public StoreProductService(StoreContextProvider storeContextProvider,
                               StoreProfileProvider storeProfileProvider,
                               SkuAreaRuleEvaluator areaRuleEvaluator,
                               ProductSpuMapper spuMapper,
                               ProductSkuMapper skuMapper,
                               SkuStorePriceMapper storePriceMapper,
                               SkuLadderPriceMapper ladderPriceMapper,
                               ProductPricingFacade pricingFacade,
                               PromoGiftFacade promoGiftFacade,
                               CategoryMapper categoryMapper) {
        this.storeContextProvider = storeContextProvider;
        this.storeProfileProvider = storeProfileProvider;
        this.areaRuleEvaluator = areaRuleEvaluator;
        this.spuMapper = spuMapper;
        this.skuMapper = skuMapper;
        this.storePriceMapper = storePriceMapper;
        this.ladderPriceMapper = ladderPriceMapper;
        this.pricingFacade = pricingFacade;
        this.promoGiftFacade = promoGiftFacade;
        this.categoryMapper = categoryMapper;
    }

    /** 门店端启用分类列表（仅 status=ENABLED，按 sort ASC, id ASC；给移动端分类页展示真实分类名） */
    public List<CategoryVo> listStoreCategories() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        requireProfile(ctx.currentStoreId());
        return categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                        .eq(Category::getStatus, CategoryStatus.ENABLED.name())
                        .orderByAsc(Category::getSort)
                        .orderByAsc(Category::getId))
                .stream()
                .map(CategoryVo::from)
                .toList();
    }

    public List<StoreSkuVo> listStoreProducts(Long categoryId, String keyword) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        boolean priceVisible = WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus());
        return listProductsInternal(profile, priceVisible, categoryId, keyword);
    }

    /** 业务员代下单选品：显式按归属门店重算区域限售与防扒价（调用方须先校验门店归属业务员） */
    public List<StoreSkuVo> listStoreProductsForStore(Long storeId, Long categoryId, String keyword) {
        StoreProfileInfo profile = requireProfile(storeId);
        boolean priceVisible = WholesalePricePolicy.canViewWholesalePrice(profile.authStatus());
        return listProductsInternal(profile, priceVisible, categoryId, keyword);
    }

    private List<StoreSkuVo> listProductsInternal(StoreProfileInfo profile, boolean priceVisible,
                                                  Long categoryId, String keyword) {
        LambdaQueryWrapper<ProductSpu> spuWrapper = new LambdaQueryWrapper<ProductSpu>()
                .eq(ProductSpu::getStatus, ProductStatus.ON_SHELF.name());
        if (categoryId != null) {
            spuWrapper.eq(ProductSpu::getCategoryId, categoryId);
        }
        List<ProductSpu> spus = spuMapper.selectList(spuWrapper);
        if (spus.isEmpty()) {
            return List.of();
        }
        Map<Long, ProductSpu> spuMap = spus.stream().collect(Collectors.toMap(ProductSpu::getId, Function.identity()));
        List<ProductSku> skus = skuMapper.selectList(new LambdaQueryWrapper<ProductSku>()
                .eq(ProductSku::getStatus, ProductStatus.ON_SHELF.name())
                .in(ProductSku::getSpuId, spuMap.keySet()));
        if (skus.isEmpty()) {
            return List.of();
        }
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        List<SkuAreaRule> activeRules = areaRuleEvaluator.loadActiveRules();
        Comparator<ProductSku> comparator = Comparator
                .comparingInt((ProductSku s) -> {
                    ProductSpu spu = spuMap.get(s.getSpuId());
                    return spu == null || spu.getSort() == null ? 0 : spu.getSort();
                })
                .thenComparingInt(s -> s.getSort() == null ? 0 : s.getSort())
                .thenComparing(ProductSku::getId);
        return skus.stream()
                .filter(sku -> {
                    ProductSpu spu = spuMap.get(sku.getSpuId());
                    if (spu == null) {
                        return false;
                    }
                    if (!kw.isEmpty() && !(contains(spu.getName(), kw) || contains(sku.getName(), kw)
                            || contains(sku.getSkuCode(), kw))) {
                        return false;
                    }
                    if (sku.getIsGiftOnly() != null && sku.getIsGiftOnly() == 1) {
                        return false;
                    }
                    return areaRuleEvaluator.isAllowedForSale(sku, spu, activeRules, profile);
                })
                .sorted(comparator)
                .map(sku -> {
                    ProductSpu spu = spuMap.get(sku.getSpuId());
                    return new StoreSkuVo(sku.getId(), spu.getId(), sku.getSkuCode(), sku.getName(), spu.getName(),
                            spu.getCategoryId(), sku.getFlavor(), sku.getSpec(), sku.getBoxQty(), spu.getMainImage(),
                            sku.getMoq(), sku.getMixGroup(),
                            priceVisible ? scale(sku.getBasePrice()) : null, priceVisible);
                })
                .toList();
    }

    public StoreSkuDetailVo getStoreProductDetail(Long skuId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        boolean priceVisible = WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus());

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
        if (sku.getIsGiftOnly() != null && sku.getIsGiftOnly() == 1) {
            throw new BizException(ProductErrorCode.GIFT_NOT_SELLABLE);
        }
        List<SkuAreaRule> activeRules = areaRuleEvaluator.loadActiveRules();
        if (!areaRuleEvaluator.isAllowedForSale(sku, spu, activeRules, profile)) {
            throw new BizException(ProductErrorCode.AREA_NOT_ALLOWED);
        }

        BigDecimal basePrice = null;
        BigDecimal storeSpecificPrice = null;
        List<LadderPriceVo> ladderPrices = null;
        if (priceVisible) {
            basePrice = scale(sku.getBasePrice());
            LocalDateTime now = LocalDateTime.now();
            SkuStorePrice storePrice = storePriceMapper.selectOne(new LambdaQueryWrapper<SkuStorePrice>()
                    .eq(SkuStorePrice::getSkuId, skuId)
                    .eq(SkuStorePrice::getStoreId, ctx.currentStoreId())
                    .eq(SkuStorePrice::getStatus, 1)
                    .and(w -> w.isNull(SkuStorePrice::getEffectiveStart).or().le(SkuStorePrice::getEffectiveStart, now))
                    .and(w -> w.isNull(SkuStorePrice::getEffectiveEnd).or().ge(SkuStorePrice::getEffectiveEnd, now))
                    .last("LIMIT 1"));
            if (storePrice != null) {
                storeSpecificPrice = scale(storePrice.getPrice());
            }
            ladderPrices = ladderPriceMapper.selectList(new LambdaQueryWrapper<SkuLadderPrice>()
                            .eq(SkuLadderPrice::getSkuId, skuId)
                            .eq(SkuLadderPrice::getStatus, 1)
                            .orderByAsc(SkuLadderPrice::getMinQty)
                            .orderByAsc(SkuLadderPrice::getId))
                    .stream()
                    .map(l -> new LadderPriceVo(l.getMinQty(), l.getMaxQty(), scale(l.getPrice())))
                    .toList();
        }
        return new StoreSkuDetailVo(sku.getId(), spu.getId(), sku.getSkuCode(), sku.getName(), spu.getName(),
                spu.getBrand(), spu.getCategoryId(), sku.getFlavor(), sku.getSpec(), sku.getBoxQty(),
                spu.getMainImage(), spu.getDescription(), sku.getMoq(), sku.getMixGroup(), spu.getUnit(),
                sku.getStatus(), basePrice, storeSpecificPrice, ladderPrices, priceVisible);
    }

    /** 报价预览：全部单价/金额/赠品由后端重算，未认证门店直接 400 STORE_400_001 */
    public QuoteResultVo quote(QuoteRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        return quoteInternal(ctx.currentStoreId(), request == null ? null : request.items());
    }

    /** 业务员代下单报价：按归属门店认证状态防扒价，复用价格/区域/MOQ/买赠同一套重算逻辑 */
    public QuoteResultVo quoteForStore(Long storeId, List<PurchaseItem> items) {
        StoreProfileInfo profile = requireProfile(storeId);
        if (!WholesalePricePolicy.canViewWholesalePrice(profile.authStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        return quoteInternal(storeId, items);
    }

    private QuoteResultVo quoteInternal(Long storeId, List<PurchaseItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "items 不能为空");
        }
        List<PurchaseItem> merged = mergeItems(items);
        pricingFacade.validatePurchaseRules(storeId, merged);
        List<PriceQuoteSnapshot> priced = pricingFacade.calculatePrices(storeId, merged);
        List<PromoItem> promoItems = priced.stream()
                .map(p -> new PromoItem(p.skuId(), p.skuName(), p.qty(), p.lineAmount()))
                .toList();
        List<GiftSnapshot> gifts = promoGiftFacade.calculateGifts(storeId, promoItems);
        BigDecimal goodsAmount = priced.stream()
                .map(PriceQuoteSnapshot::lineAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new QuoteResultVo(priced, goodsAmount, goodsAmount, gifts);
    }

    private List<PurchaseItem> mergeItems(List<PurchaseItem> items) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (PurchaseItem item : items) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "商品明细不合法");
            }
            merged.merge(item.skuId(), item.qty(), Integer::sum);
        }
        return merged.entrySet().stream().map(e -> new PurchaseItem(e.getKey(), e.getValue())).toList();
    }

    private StoreProfileInfo requireProfile(Long storeId) {
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(storeId);
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        return profile;
    }

    private boolean contains(String source, String keyword) {
        return source != null && source.toLowerCase().contains(keyword);
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
