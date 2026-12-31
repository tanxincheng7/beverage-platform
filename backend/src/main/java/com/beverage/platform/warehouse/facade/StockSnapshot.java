package com.beverage.platform.warehouse.facade;

/**
 * 库存快照（箱）。scrapQty 为报损隔离库存。
 */
public record StockSnapshot(Long warehouseId, Long skuId, int physicalQty, int lockedQty, int availableQty, int scrapQty) {
}
