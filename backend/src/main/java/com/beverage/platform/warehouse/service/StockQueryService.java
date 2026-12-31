package com.beverage.platform.warehouse.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.dto.PageResultVo;
import com.beverage.platform.warehouse.dto.StockLogVo;
import com.beverage.platform.warehouse.dto.WarehouseStockVo;
import com.beverage.platform.warehouse.entity.StockLog;
import com.beverage.platform.warehouse.entity.Warehouse;
import com.beverage.platform.warehouse.entity.WarehouseStock;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.mapper.StockLogMapper;
import com.beverage.platform.warehouse.mapper.WarehouseMapper;
import com.beverage.platform.warehouse.mapper.WarehouseStockMapper;

/**
 * 后台分仓库存与库存流水分页查询（手动 LIMIT/OFFSET 分页）。
 */
@Service
public class StockQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final WarehouseStockMapper stockMapper;
    private final StockLogMapper stockLogMapper;
    private final WarehouseMapper warehouseMapper;

    public StockQueryService(WarehouseStockMapper stockMapper,
                             StockLogMapper stockLogMapper,
                             WarehouseMapper warehouseMapper) {
        this.stockMapper = stockMapper;
        this.stockLogMapper = stockLogMapper;
        this.warehouseMapper = warehouseMapper;
    }

    public PageResultVo<WarehouseStockVo> pageStocks(Long warehouseId, Long skuId, Integer lowStockThreshold,
                                                     Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        Long total = stockMapper.selectCount(stockWrapper(warehouseId, skuId, lowStockThreshold));
        long totalCount = total == null ? 0 : total;
        List<WarehouseStock> rows = stockMapper.selectList(stockWrapper(warehouseId, skuId, lowStockThreshold)
                .orderByAsc(WarehouseStock::getWarehouseId)
                .orderByAsc(WarehouseStock::getSkuId)
                .last("LIMIT " + ((long) (p - 1) * s) + "," + s));
        Map<Long, String> warehouseNames = new HashMap<>();
        for (WarehouseStock row : rows) {
            if (!warehouseNames.containsKey(row.getWarehouseId())) {
                Warehouse warehouse = warehouseMapper.selectById(row.getWarehouseId());
                warehouseNames.put(row.getWarehouseId(), warehouse == null ? null : warehouse.getName());
            }
        }
        List<WarehouseStockVo> records = rows.stream()
                .map(r -> new WarehouseStockVo(r.getId(), r.getWarehouseId(), warehouseNames.get(r.getWarehouseId()),
                        r.getSkuId(), r.getPhysicalQty(), r.getLockedQty(), r.getAvailableQty(), r.getScrapQty(),
                        r.getVersion(), r.getUpdateTime()))
                .toList();
        return new PageResultVo<>(records, totalCount, p, s);
    }

    public PageResultVo<StockLogVo> pageLogs(Long warehouseId, Long skuId, String logType, String bizNo,
                                             Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        Long total = stockLogMapper.selectCount(logWrapper(warehouseId, skuId, logType, bizNo));
        long totalCount = total == null ? 0 : total;
        List<StockLog> rows = stockLogMapper.selectList(logWrapper(warehouseId, skuId, logType, bizNo)
                .orderByDesc(StockLog::getId)
                .last("LIMIT " + ((long) (p - 1) * s) + "," + s));
        return new PageResultVo<>(rows.stream().map(StockLogVo::from).toList(), totalCount, p, s);
    }

    private LambdaQueryWrapper<WarehouseStock> stockWrapper(Long warehouseId, Long skuId, Integer lowStockThreshold) {
        LambdaQueryWrapper<WarehouseStock> wrapper = new LambdaQueryWrapper<>();
        if (warehouseId != null) {
            wrapper.eq(WarehouseStock::getWarehouseId, warehouseId);
        }
        if (skuId != null) {
            wrapper.eq(WarehouseStock::getSkuId, skuId);
        }
        if (lowStockThreshold != null) {
            wrapper.le(WarehouseStock::getAvailableQty, lowStockThreshold);
        }
        return wrapper;
    }

    private LambdaQueryWrapper<StockLog> logWrapper(Long warehouseId, Long skuId, String logType, String bizNo) {
        LambdaQueryWrapper<StockLog> wrapper = new LambdaQueryWrapper<>();
        if (warehouseId != null) {
            wrapper.eq(StockLog::getWarehouseId, warehouseId);
        }
        if (skuId != null) {
            wrapper.eq(StockLog::getSkuId, skuId);
        }
        if (logType != null && !logType.isBlank()) {
            wrapper.eq(StockLog::getLogType, logType.trim());
        }
        if (bizNo != null && !bizNo.isBlank()) {
            wrapper.eq(StockLog::getBizNo, bizNo.trim());
        }
        return wrapper;
    }

    private int normalizePage(Integer page) {
        int p = page == null ? 1 : page;
        if (p < 1) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "page 必须大于 0");
        }
        return p;
    }

    private int normalizeSize(Integer size) {
        int s = size == null ? 20 : size;
        if (s < 1 || s > MAX_PAGE_SIZE) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "size 取值范围 1~100");
        }
        return s;
    }
}
