package com.beverage.platform.warehouse.dto;

import java.time.LocalDateTime;

public record WarehouseStockVo(
        Long id, Long warehouseId, String warehouseName, Long skuId, int physicalQty, int lockedQty,
        int availableQty, int scrapQty, Integer version, LocalDateTime updateTime) {
}
