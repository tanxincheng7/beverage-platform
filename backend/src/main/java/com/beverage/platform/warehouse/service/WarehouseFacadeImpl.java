package com.beverage.platform.warehouse.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.WarehouseStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.entity.Warehouse;
import com.beverage.platform.warehouse.entity.WarehouseCoverage;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.facade.WarehouseFacade;
import com.beverage.platform.warehouse.facade.WarehouseInfo;
import com.beverage.platform.warehouse.mapper.WarehouseCoverageMapper;
import com.beverage.platform.warehouse.mapper.WarehouseMapper;

/**
 * 默认选仓：市级精确匹配 → 省级通配（city_code=''）→ 兜底默认总厂仓；均无抛 WAREHOUSE_409_001。
 */
@Service
public class WarehouseFacadeImpl implements WarehouseFacade {

    private final WarehouseMapper warehouseMapper;
    private final WarehouseCoverageMapper coverageMapper;

    public WarehouseFacadeImpl(WarehouseMapper warehouseMapper, WarehouseCoverageMapper coverageMapper) {
        this.warehouseMapper = warehouseMapper;
        this.coverageMapper = coverageMapper;
    }

    @Override
    public WarehouseInfo matchWarehouse(String provinceCode, String cityCode) {
        String province = provinceCode == null ? "" : provinceCode.trim();
        String city = cityCode == null ? "" : cityCode.trim();
        if (!province.isEmpty()) {
            if (!city.isEmpty()) {
                Warehouse matched = firstEnabledWarehouseByCoverage(province, city);
                if (matched != null) {
                    return toInfo(matched);
                }
            }
            Warehouse matched = firstEnabledWarehouseByCoverage(province, "");
            if (matched != null) {
                return toInfo(matched);
            }
        }
        Warehouse defaultWarehouse = warehouseMapper.selectOne(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getIsDefault, 1)
                .eq(Warehouse::getStatus, WarehouseStatus.ENABLED.name())
                .orderByAsc(Warehouse::getSort)
                .orderByAsc(Warehouse::getId)
                .last("LIMIT 1"));
        if (defaultWarehouse == null) {
            throw new BizException(WarehouseErrorCode.NO_WAREHOUSE_COVERAGE);
        }
        return toInfo(defaultWarehouse);
    }

    @Override
    public WarehouseInfo getWarehouse(Long warehouseId) {
        Warehouse warehouse = warehouseId == null ? null : warehouseMapper.selectById(warehouseId);
        if (warehouse == null) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
        return toInfo(warehouse);
    }

    private Warehouse firstEnabledWarehouseByCoverage(String provinceCode, String cityCode) {
        List<WarehouseCoverage> coverages = coverageMapper.selectList(new LambdaQueryWrapper<WarehouseCoverage>()
                .eq(WarehouseCoverage::getProvinceCode, provinceCode)
                .eq(WarehouseCoverage::getCityCode, cityCode)
                .eq(WarehouseCoverage::getStatus, 1)
                .orderByDesc(WarehouseCoverage::getPriority)
                .orderByAsc(WarehouseCoverage::getId));
        for (WarehouseCoverage coverage : coverages) {
            Warehouse warehouse = warehouseMapper.selectById(coverage.getWarehouseId());
            if (warehouse != null && WarehouseStatus.ENABLED.name().equals(warehouse.getStatus())) {
                return warehouse;
            }
        }
        return null;
    }

    private WarehouseInfo toInfo(Warehouse warehouse) {
        return new WarehouseInfo(warehouse.getId(), warehouse.getWarehouseNo(), warehouse.getName(), warehouse.getType(),
                warehouse.getStatus());
    }
}
