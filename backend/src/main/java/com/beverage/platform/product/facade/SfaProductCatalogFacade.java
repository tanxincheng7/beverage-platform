package com.beverage.platform.product.facade;

import java.util.List;

import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuVo;

/**
 * 业务员代下单选品/报价只读 Facade：按指定门店重算价格、区域限售与买赠，复用门店端同一套计价与防扒价逻辑。
 */
public interface SfaProductCatalogFacade {

    List<StoreSkuVo> listProducts(Long storeId, Long categoryId, String keyword);

    QuoteResultVo quote(Long storeId, List<PurchaseItem> items);
}
