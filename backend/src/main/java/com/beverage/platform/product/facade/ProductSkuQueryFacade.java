package com.beverage.platform.product.facade;

import java.math.BigDecimal;

/**
 * 商品 SKU 最小只读查询 Facade（供 warehouse / order 等模块使用，不暴露 product 内部 mapper/entity）。
 */
public interface ProductSkuQueryFacade {

    /** 校验 SKU 存在（未逻辑删除），不存在抛 PRODUCT_404_001 */
    void requireSkuExists(Long skuId);

    /** SKU 基础快照（含所属 SPU 名称与上下架状态）；不存在返回 null */
    ProductSkuBasic getSkuBasic(Long skuId);

    /** 区域防串货可售判定（SKU 级 + SPU 级规则并集，语义见 docs/api/product.md §4）；SKU/SPU 不存在返回 false */
    boolean isAreaAllowed(Long skuId, String provinceCode, String cityCode);

    record ProductSkuBasic(
            Long skuId,
            Long spuId,
            String skuCode,
            String skuName,
            String spuName,
            String spec,
            String imageUrl,
            Integer boxQty,
            Integer moq,
            String mixGroup,
            BigDecimal basePrice,
            String skuStatus,
            String spuStatus,
            boolean giftOnly) {
    }
}
