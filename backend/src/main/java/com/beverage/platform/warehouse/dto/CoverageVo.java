package com.beverage.platform.warehouse.dto;

import java.time.LocalDateTime;

import com.beverage.platform.warehouse.entity.WarehouseCoverage;

public record CoverageVo(
        Long id, Long warehouseId, String provinceCode, String cityCode, Integer priority, Integer status,
        LocalDateTime createTime) {

    public static CoverageVo from(WarehouseCoverage c) {
        return new CoverageVo(c.getId(), c.getWarehouseId(), c.getProvinceCode(), c.getCityCode(),
                c.getPriority(), c.getStatus(), c.getCreateTime());
    }
}
