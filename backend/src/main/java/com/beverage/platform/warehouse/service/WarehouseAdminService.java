package com.beverage.platform.warehouse.service;

import java.util.List;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.WarehouseStatus;
import com.beverage.platform.common.enums.WarehouseType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.warehouse.dto.CoverageCreateRequest;
import com.beverage.platform.warehouse.dto.CoverageVo;
import com.beverage.platform.warehouse.dto.WarehouseSaveRequest;
import com.beverage.platform.warehouse.dto.WarehouseVo;
import com.beverage.platform.warehouse.entity.Warehouse;
import com.beverage.platform.warehouse.entity.WarehouseCoverage;
import com.beverage.platform.warehouse.entity.WarehouseStock;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.mapper.WarehouseCoverageMapper;
import com.beverage.platform.warehouse.mapper.WarehouseMapper;
import com.beverage.platform.warehouse.mapper.WarehouseStockMapper;

/**
 * 仓库档案与覆盖区域后台管理（写操作限 SUPER_ADMIN/ADMIN）。
 */
@Service
public class WarehouseAdminService {

    private final WarehouseMapper warehouseMapper;
    private final WarehouseCoverageMapper coverageMapper;
    private final WarehouseStockMapper stockMapper;

    public WarehouseAdminService(WarehouseMapper warehouseMapper,
                                 WarehouseCoverageMapper coverageMapper,
                                 WarehouseStockMapper stockMapper) {
        this.warehouseMapper = warehouseMapper;
        this.coverageMapper = coverageMapper;
        this.stockMapper = stockMapper;
    }

    public List<WarehouseVo> listWarehouses(String status, String keyword) {
        LambdaQueryWrapper<Warehouse> wrapper = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            wrapper.eq(Warehouse::getStatus, parseEnum(status, WarehouseStatus.class).name());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Warehouse::getName, kw).or().like(Warehouse::getWarehouseNo, kw));
        }
        wrapper.orderByAsc(Warehouse::getSort).orderByAsc(Warehouse::getId);
        return warehouseMapper.selectList(wrapper).stream().map(WarehouseVo::from).toList();
    }

    @Transactional
    public WarehouseVo createWarehouse(WarehouseSaveRequest req, Long operatorId) {
        String warehouseNo = req.warehouseNo().trim();
        Long dup = warehouseMapper.selectCount(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getWarehouseNo, warehouseNo));
        if (dup != null && dup > 0) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_OR_COVERAGE_DUPLICATED);
        }
        Warehouse warehouse = new Warehouse();
        warehouse.setId(IdWorker.getId());
        applyFields(warehouse, req);
        warehouse.setStatus(parseEnumOrDefault(req.status(), WarehouseStatus.class, WarehouseStatus.ENABLED).name());
        warehouse.setCreateBy(operatorId);
        warehouse.setUpdateBy(operatorId);
        try {
            warehouseMapper.insert(warehouse);
        } catch (DuplicateKeyException e) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_OR_COVERAGE_DUPLICATED);
        }
        if (warehouse.getIsDefault() != null && warehouse.getIsDefault() == 1) {
            clearOtherDefaults(warehouse.getId());
        }
        return WarehouseVo.from(warehouseMapper.selectById(warehouse.getId()));
    }

    @Transactional
    public WarehouseVo updateWarehouse(Long id, WarehouseSaveRequest req, Long operatorId) {
        Warehouse existing = id == null ? null : warehouseMapper.selectById(id);
        if (existing == null) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
        String warehouseNo = req.warehouseNo().trim();
        Long dup = warehouseMapper.selectCount(new LambdaQueryWrapper<Warehouse>()
                .eq(Warehouse::getWarehouseNo, warehouseNo)
                .ne(Warehouse::getId, id));
        if (dup != null && dup > 0) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_OR_COVERAGE_DUPLICATED);
        }
        applyFields(existing, req);
        if (req.status() != null) {
            existing.setStatus(parseEnum(req.status(), WarehouseStatus.class).name());
        }
        existing.setUpdateBy(operatorId);
        try {
            warehouseMapper.updateById(existing);
        } catch (DuplicateKeyException e) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_OR_COVERAGE_DUPLICATED);
        }
        if (existing.getIsDefault() != null && existing.getIsDefault() == 1) {
            clearOtherDefaults(id);
        }
        return WarehouseVo.from(warehouseMapper.selectById(id));
    }

    @Transactional
    public int batchDeleteWarehouses(List<Long> ids) {
        List<Long> distinct = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "ids 不能为空");
        }
        Long coverageCount = coverageMapper.selectCount(new LambdaQueryWrapper<WarehouseCoverage>()
                .in(WarehouseCoverage::getWarehouseId, distinct));
        Long stockCount = stockMapper.selectCount(new LambdaQueryWrapper<WarehouseStock>()
                .in(WarehouseStock::getWarehouseId, distinct));
        if ((coverageCount != null && coverageCount > 0) || (stockCount != null && stockCount > 0)) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_DELETE_BLOCKED);
        }
        return warehouseMapper.deleteByIds(distinct);
    }

    public List<CoverageVo> listCoverages(Long warehouseId) {
        requireWarehouse(warehouseId);
        return coverageMapper.selectList(new LambdaQueryWrapper<WarehouseCoverage>()
                        .eq(WarehouseCoverage::getWarehouseId, warehouseId)
                        .orderByDesc(WarehouseCoverage::getPriority)
                        .orderByAsc(WarehouseCoverage::getId))
                .stream().map(CoverageVo::from).toList();
    }

    @Transactional
    public CoverageVo createCoverage(Long warehouseId, CoverageCreateRequest req, Long operatorId) {
        requireWarehouse(warehouseId);
        String province = req.provinceCode() == null ? "" : req.provinceCode().trim();
        if (province.isEmpty()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "provinceCode 不能为空");
        }
        WarehouseCoverage coverage = new WarehouseCoverage();
        coverage.setId(IdWorker.getId());
        coverage.setWarehouseId(warehouseId);
        coverage.setProvinceCode(province);
        coverage.setCityCode(req.cityCode() == null ? "" : req.cityCode().trim());
        coverage.setPriority(req.priority() == null ? 0 : req.priority());
        coverage.setStatus(1);
        coverage.setCreateBy(operatorId);
        try {
            coverageMapper.insert(coverage);
        } catch (DuplicateKeyException e) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_OR_COVERAGE_DUPLICATED);
        }
        return CoverageVo.from(coverageMapper.selectById(coverage.getId()));
    }

    @Transactional
    public void deleteCoverage(Long coverageId) {
        WarehouseCoverage coverage = coverageId == null ? null : coverageMapper.selectById(coverageId);
        if (coverage == null) {
            throw new BizException(WarehouseErrorCode.COVERAGE_NOT_FOUND);
        }
        coverageMapper.deleteById(coverageId);
    }

    private void applyFields(Warehouse warehouse, WarehouseSaveRequest req) {
        warehouse.setWarehouseNo(req.warehouseNo().trim());
        warehouse.setName(req.name().trim());
        warehouse.setType(parseEnumOrDefault(req.type(), WarehouseType.class, WarehouseType.REGION).name());
        warehouse.setProvinceCode(req.provinceCode() == null ? "" : req.provinceCode().trim());
        warehouse.setCityCode(req.cityCode() == null ? "" : req.cityCode().trim());
        warehouse.setAddress(req.address() == null ? null : req.address().trim());
        warehouse.setContactName(req.contactName() == null ? null : req.contactName().trim());
        warehouse.setContactPhone(req.contactPhone() == null ? null : req.contactPhone().trim());
        warehouse.setIsDefault(req.isDefault() != null && req.isDefault() ? 1 : 0);
        warehouse.setSort(req.sort() == null ? 0 : req.sort());
    }

    private void clearOtherDefaults(Long keepId) {
        warehouseMapper.update(null, new LambdaUpdateWrapper<Warehouse>()
                .ne(Warehouse::getId, keepId)
                .eq(Warehouse::getIsDefault, 1)
                .set(Warehouse::getIsDefault, 0));
    }

    private void requireWarehouse(Long warehouseId) {
        if (warehouseId == null || warehouseMapper.selectById(warehouseId) == null) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    private <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_CONFIG_INVALID, "非法的枚举值: " + value);
        }
    }

    private <E extends Enum<E>> E parseEnumOrDefault(String value, Class<E> type, E defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return parseEnum(value, type);
    }
}
