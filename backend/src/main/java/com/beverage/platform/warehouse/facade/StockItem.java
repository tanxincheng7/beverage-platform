package com.beverage.platform.warehouse.facade;

/**
 * 库存操作明细（skuId + Box 数量）。
 */
public record StockItem(Long skuId, Integer qty) {
}
