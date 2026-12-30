package com.beverage.platform.product.facade;

/**
 * 商品 SKU 最小只读查询 Facade（供 warehouse 等模块校验 SKU 是否存在，不暴露 product 内部 mapper/entity）。
 */
public interface ProductSkuQueryFacade {

    /** 校验 SKU 存在（未逻辑删除），不存在抛 PRODUCT_404_001 */
    void requireSkuExists(Long skuId);
}
