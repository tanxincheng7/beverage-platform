package com.beverage.platform.product.service;

import java.util.List;

import org.springframework.stereotype.Component;

import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuVo;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.product.facade.SfaProductCatalogFacade;

@Component
public class SfaProductCatalogFacadeImpl implements SfaProductCatalogFacade {

    private final StoreProductService storeProductService;

    public SfaProductCatalogFacadeImpl(StoreProductService storeProductService) {
        this.storeProductService = storeProductService;
    }

    @Override
    public List<StoreSkuVo> listProducts(Long storeId, Long categoryId, String keyword) {
        return storeProductService.listStoreProductsForStore(storeId, categoryId, keyword);
    }

    @Override
    public QuoteResultVo quote(Long storeId, List<PurchaseItem> items) {
        return storeProductService.quoteForStore(storeId, items);
    }
}
