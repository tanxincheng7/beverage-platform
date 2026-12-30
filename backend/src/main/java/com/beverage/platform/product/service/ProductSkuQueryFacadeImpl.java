package com.beverage.platform.product.service;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.product.mapper.ProductSkuMapper;

@Service
public class ProductSkuQueryFacadeImpl implements ProductSkuQueryFacade {

    private final ProductSkuMapper skuMapper;

    public ProductSkuQueryFacadeImpl(ProductSkuMapper skuMapper) {
        this.skuMapper = skuMapper;
    }

    @Override
    public void requireSkuExists(Long skuId) {
        if (skuId == null || skuMapper.selectById(skuId) == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
    }
}
