package com.beverage.platform.warehouse.dto;

import java.time.LocalDateTime;

import com.beverage.platform.warehouse.entity.Warehouse;

public record WarehouseVo(
        Long id, String warehouseNo, String name, String type, String provinceCode, String cityCode,
        String address, String contactName, String contactPhone, boolean isDefault, Integer sort, String status,
        LocalDateTime createTime, LocalDateTime updateTime) {

    public static WarehouseVo from(Warehouse w) {
        return new WarehouseVo(w.getId(), w.getWarehouseNo(), w.getName(), w.getType(), w.getProvinceCode(),
                w.getCityCode(), w.getAddress(), w.getContactName(), w.getContactPhone(),
                w.getIsDefault() != null && w.getIsDefault() == 1, w.getSort(), w.getStatus(),
                w.getCreateTime(), w.getUpdateTime());
    }
}
