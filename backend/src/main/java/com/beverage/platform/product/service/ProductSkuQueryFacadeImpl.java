package com.beverage.platform.product.service;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;

@Service
public class ProductSkuQueryFacadeImpl implements ProductSkuQueryFacade {

    private final ProductSkuMapper skuMapper;
    private final ProductSpuMapper spuMapper;
    private final SkuAreaRuleEvaluator areaRuleEvaluator;

    public ProductSkuQueryFacadeImpl(ProductSkuMapper skuMapper,
                                     ProductSpuMapper spuMapper,
                                     SkuAreaRuleEvaluator areaRuleEvaluator) {
        this.skuMapper = skuMapper;
        this.spuMapper = spuMapper;
        this.areaRuleEvaluator = areaRuleEvaluator;
    }

    @Override
    public void requireSkuExists(Long skuId) {
        if (skuId == null || skuMapper.selectById(skuId) == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
    }

    @Override
    public ProductSkuBasic getSkuBasic(Long skuId) {
        ProductSku sku = skuId == null ? null : skuMapper.selectById(skuId);
        if (sku == null) {
            return null;
        }
        ProductSpu spu = sku.getSpuId() == null ? null : spuMapper.selectById(sku.getSpuId());
        return new ProductSkuBasic(sku.getId(), sku.getSpuId(), sku.getSkuCode(), sku.getName(),
                spu == null ? null : spu.getName(), sku.getSpec(), spu == null ? null : spu.getMainImage(),
                sku.getBoxQty(), sku.getMoq(), sku.getMixGroup(), sku.getBasePrice(), sku.getStatus(),
                spu == null ? null : spu.getStatus(), sku.getIsGiftOnly() != null && sku.getIsGiftOnly() == 1);
    }

    @Override
    public boolean isAreaAllowed(Long skuId, String provinceCode, String cityCode) {
        ProductSku sku = skuId == null ? null : skuMapper.selectById(skuId);
        if (sku == null) {
            return false;
        }
        ProductSpu spu = sku.getSpuId() == null ? null : spuMapper.selectById(sku.getSpuId());
        if (spu == null) {
            return false;
        }
        StoreProfileInfo profile = new StoreProfileInfo(0L, provinceCode, cityCode, "", "APPROVED");
        return areaRuleEvaluator.isAllowedForSale(sku, spu, areaRuleEvaluator.loadActiveRules(), profile);
    }
}
