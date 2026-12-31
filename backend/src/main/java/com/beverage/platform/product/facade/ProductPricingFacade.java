package com.beverage.platform.product.facade;

import java.util.List;

/**
 * 商品计价 / 购买规则对外 Facade（供 order / sfa 等模块调用）。
 */
public interface ProductPricingFacade {

    /** 计算单个 SKU 在指定门店、数量下的 4 级专属价格快照 */
    PriceQuoteSnapshot calculatePrice(Long storeId, Long skuId, int qty);

    /** 批量计算 4 级专属价格快照（明细不可为空） */
    List<PriceQuoteSnapshot> calculatePrices(Long storeId, List<PurchaseItem> items);

    /**
     * 校验购买规则：SKU/SPU 上架、赠品不可单独下单、区域可售、单品 MOQ 与跨口味混批。
     * 同一 skuId 重复行自动合并数量。
     */
    void validatePurchaseRules(Long storeId, List<PurchaseItem> items);
}
