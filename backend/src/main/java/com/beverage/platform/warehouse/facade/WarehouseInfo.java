package com.beverage.platform.warehouse.facade;

/**
 * 仓库对外只读信息。
 */
public record WarehouseInfo(Long warehouseId, String warehouseNo, String name, String type, String status) {
}
