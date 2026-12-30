package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.warehouse.facade.StockItem;

/**
 * 订单明细通用工具：重复 sku 合并、明细转库存操作项、金额 2 位 HALF_UP。
 */
public final class OrderItemSupport {

    private OrderItemSupport() {
    }

    public static BigDecimal zero() {
        return new BigDecimal("0.00");
    }

    public static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    public static List<PurchaseItem> mergePurchaseItems(List<PurchaseItem> items) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (PurchaseItem item : items) {
            merged.merge(item.skuId(), item.qty(), Integer::sum);
        }
        List<PurchaseItem> result = new ArrayList<>();
        merged.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> result.add(new PurchaseItem(e.getKey(), e.getValue())));
        return result;
    }

    /** 订单全部明细（主品 + 赠品）按 sku 合并为库存操作明细（按 skuId 升序） */
    public static List<StockItem> toStockItems(List<OrderItem> items) {
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (OrderItem item : items) {
            merged.merge(item.getSkuId(), item.getQty(), Integer::sum);
        }
        List<StockItem> result = new ArrayList<>();
        merged.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> result.add(new StockItem(e.getKey(), e.getValue())));
        return result;
    }
}
