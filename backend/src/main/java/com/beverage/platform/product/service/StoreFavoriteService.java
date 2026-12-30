package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.policy.WholesalePricePolicy;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.product.dto.StoreFavoriteVo;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.entity.SkuAreaRule;
import com.beverage.platform.product.entity.StoreFavorite;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;
import com.beverage.platform.product.mapper.StoreFavoriteMapper;

/**
 * 门店常购清单：归属一律取服务端 StoreContext.currentStoreId（忽略请求中的任何 storeId，防 IDOR）；
 * 列表同步套用区域防串货过滤与防扒价脱敏；重复收藏幂等。
 */
@Service
public class StoreFavoriteService {

    private final StoreContextProvider storeContextProvider;
    private final StoreProfileProvider storeProfileProvider;
    private final SkuAreaRuleEvaluator areaRuleEvaluator;
    private final StoreFavoriteMapper favoriteMapper;
    private final ProductSkuMapper skuMapper;
    private final ProductSpuMapper spuMapper;

    public StoreFavoriteService(StoreContextProvider storeContextProvider,
                                StoreProfileProvider storeProfileProvider,
                                SkuAreaRuleEvaluator areaRuleEvaluator,
                                StoreFavoriteMapper favoriteMapper,
                                ProductSkuMapper skuMapper,
                                ProductSpuMapper spuMapper) {
        this.storeContextProvider = storeContextProvider;
        this.storeProfileProvider = storeProfileProvider;
        this.areaRuleEvaluator = areaRuleEvaluator;
        this.favoriteMapper = favoriteMapper;
        this.skuMapper = skuMapper;
        this.spuMapper = spuMapper;
    }

    public List<StoreFavoriteVo> listFavorites() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        boolean priceVisible = WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus());
        List<StoreFavorite> favorites = favoriteMapper.selectList(new LambdaQueryWrapper<StoreFavorite>()
                .eq(StoreFavorite::getStoreId, ctx.currentStoreId())
                .orderByDesc(StoreFavorite::getId));
        if (favorites.isEmpty()) {
            return List.of();
        }
        List<Long> skuIds = favorites.stream().map(StoreFavorite::getSkuId).distinct().toList();
        Map<Long, ProductSku> skuMap = skuMapper.selectList(new LambdaQueryWrapper<ProductSku>()
                        .in(ProductSku::getId, skuIds))
                .stream().collect(Collectors.toMap(ProductSku::getId, Function.identity()));
        Map<Long, ProductSpu> spuMap = new java.util.HashMap<>();
        for (ProductSku sku : skuMap.values()) {
            if (!spuMap.containsKey(sku.getSpuId())) {
                ProductSpu spu = spuMapper.selectById(sku.getSpuId());
                if (spu != null) {
                    spuMap.put(sku.getSpuId(), spu);
                }
            }
        }
        List<SkuAreaRule> activeRules = areaRuleEvaluator.loadActiveRules();
        return favorites.stream()
                .filter(fav -> {
                    ProductSku sku = skuMap.get(fav.getSkuId());
                    if (sku == null || !ProductStatus.ON_SHELF.name().equals(sku.getStatus())) {
                        return false;
                    }
                    if (sku.getIsGiftOnly() != null && sku.getIsGiftOnly() == 1) {
                        return false;
                    }
                    ProductSpu spu = spuMap.get(sku.getSpuId());
                    if (spu == null || !ProductStatus.ON_SHELF.name().equals(spu.getStatus())) {
                        return false;
                    }
                    return areaRuleEvaluator.isAllowedForSale(sku, spu, activeRules, profile);
                })
                .map(fav -> {
                    ProductSku sku = skuMap.get(fav.getSkuId());
                    return new StoreFavoriteVo(fav.getId(), sku.getId(), sku.getName(),
                            priceVisible ? scale(sku.getBasePrice()) : null,
                            fav.getFreqCount(), fav.getLastOrderTime(), fav.getCreateTime());
                })
                .toList();
    }

    @Transactional
    public StoreFavoriteVo addFavorite(Long skuId) {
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
        if (!areaRuleEvaluator.isAllowedForSale(sku, spu, areaRuleEvaluator.loadActiveRules(), profile)) {
            throw new BizException(ProductErrorCode.AREA_NOT_ALLOWED);
        }
        StoreFavorite existing = findFavorite(ctx.currentStoreId(), skuId);
        if (existing != null) {
            return toVo(existing, sku, priceVisible);
        }
        StoreFavorite favorite = new StoreFavorite();
        favorite.setId(IdWorker.getId());
        favorite.setStoreId(ctx.currentStoreId());
        favorite.setSkuId(skuId);
        favorite.setFreqCount(0);
        try {
            favoriteMapper.insert(favorite);
        } catch (DuplicateKeyException e) {
            // 并发重复收藏：唯一键 uk_favorite_store_sku 兜底，幂等返回既有记录
            StoreFavorite concurrent = findFavorite(ctx.currentStoreId(), skuId);
            if (concurrent == null) {
                throw e;
            }
            return toVo(concurrent, sku, priceVisible);
        }
        return toVo(favoriteMapper.selectById(favorite.getId()), sku, priceVisible);
    }

    @Transactional
    public boolean deleteFavorite(Long favoriteId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreFavorite favorite = favoriteId == null ? null : favoriteMapper.selectById(favoriteId);
        if (favorite == null) {
            throw new BizException(ProductErrorCode.FAVORITE_NOT_FOUND);
        }
        if (!ctx.currentStoreId().equals(favorite.getStoreId())) {
            throw new BizException(ProductErrorCode.ACCESS_DENIED);
        }
        favoriteMapper.deleteById(favoriteId);
        return true;
    }

    private StoreFavorite findFavorite(Long storeId, Long skuId) {
        return favoriteMapper.selectOne(new LambdaQueryWrapper<StoreFavorite>()
                .eq(StoreFavorite::getStoreId, storeId)
                .eq(StoreFavorite::getSkuId, skuId)
                .last("LIMIT 1"));
    }

    private StoreFavoriteVo toVo(StoreFavorite fav, ProductSku sku, boolean priceVisible) {
        return new StoreFavoriteVo(fav.getId(), sku.getId(), sku.getName(),
                priceVisible ? scale(sku.getBasePrice()) : null,
                fav.getFreqCount(), fav.getLastOrderTime(), fav.getCreateTime());
    }

    private StoreProfileInfo requireProfile(Long storeId) {
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(storeId);
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        return profile;
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
