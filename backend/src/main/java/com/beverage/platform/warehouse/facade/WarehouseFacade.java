package com.beverage.platform.warehouse.facade;

/**
 * 仓库查询与默认选仓 Facade（供 order / sfa 等模块调用）。
 */
public interface WarehouseFacade {

    /**
     * 默认选仓：市级精确匹配 → 省级通配 → 兜底默认总厂仓；均无抛 WAREHOUSE_409_001。
     */
    WarehouseInfo matchWarehouse(String provinceCode, String cityCode);

    /** 按 ID 查询仓库（不存在/已删除抛 WAREHOUSE_404_001） */
    WarehouseInfo getWarehouse(Long warehouseId);
}
