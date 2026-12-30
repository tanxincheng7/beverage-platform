package com.beverage.platform.warehouse.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.TransferStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.warehouse.dto.PageResultVo;
import com.beverage.platform.warehouse.dto.StockTransferVo;
import com.beverage.platform.warehouse.dto.TransferCreateRequest;
import com.beverage.platform.warehouse.dto.TransferItemRequest;
import com.beverage.platform.warehouse.entity.StockTransfer;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;
import com.beverage.platform.warehouse.mapper.StockTransferMapper;
import com.beverage.platform.warehouse.mapper.WarehouseMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 调拨单状态机：WAIT_SHIP → IN_TRANSIT → COMPLETED；WAIT_SHIP 可 CANCELLED（不动库存）。
 * 全部状态流转使用条件 UPDATE 校验 affected == 1；库存扣减/增加在状态 CAS 同一事务内执行。
 */
@Service
public class StockTransferService {

    private static final int MAX_PAGE_SIZE = 100;

    private final StockTransferMapper transferMapper;
    private final WarehouseMapper warehouseMapper;
    private final ProductSkuQueryFacade productSkuQueryFacade;
    private final WarehouseStockFacade warehouseStockFacade;
    private final JsonMapper jsonMapper;

    public StockTransferService(StockTransferMapper transferMapper,
                                WarehouseMapper warehouseMapper,
                                ProductSkuQueryFacade productSkuQueryFacade,
                                WarehouseStockFacade warehouseStockFacade,
                                JsonMapper jsonMapper) {
        this.transferMapper = transferMapper;
        this.warehouseMapper = warehouseMapper;
        this.productSkuQueryFacade = productSkuQueryFacade;
        this.warehouseStockFacade = warehouseStockFacade;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockTransferVo create(TransferCreateRequest req, Long operatorId) {
        if (Objects.equals(req.fromWarehouseId(), req.toWarehouseId())) {
            throw new BizException(WarehouseErrorCode.SAME_WAREHOUSE);
        }
        requireWarehouse(req.fromWarehouseId());
        requireWarehouse(req.toWarehouseId());
        List<TransferItemRequest> items = normalizeItems(req.items());
        int totalQty = items.stream().mapToInt(TransferItemRequest::qty).sum();
        long id = IdWorker.getId();
        StockTransfer transfer = new StockTransfer();
        transfer.setId(id);
        transfer.setTransferNo("TR" + id);
        transfer.setFromWarehouseId(req.fromWarehouseId());
        transfer.setToWarehouseId(req.toWarehouseId());
        transfer.setItems(jsonMapper.writeValueAsString(items));
        transfer.setTotalQty(totalQty);
        transfer.setStatus(TransferStatus.WAIT_SHIP.name());
        transfer.setOperatorId(operatorId);
        transfer.setRemark(req.remark());
        transfer.setCreateBy(operatorId);
        transfer.setUpdateBy(operatorId);
        transferMapper.insert(transfer);
        return toVo(transferMapper.selectById(id));
    }

    public StockTransferVo detail(Long id) {
        return toVo(requireTransfer(id));
    }

    public PageResultVo<StockTransferVo> page(String status, Long fromWarehouseId, Long toWarehouseId,
                                              Integer page, Integer size) {
        int p = page == null ? 1 : page;
        int s = size == null ? 20 : size;
        if (p < 1 || s < 1 || s > MAX_PAGE_SIZE) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "分页参数不合法");
        }
        String parsedStatus = null;
        if (status != null && !status.isBlank()) {
            try {
                parsedStatus = TransferStatus.valueOf(status.trim()).name();
            } catch (IllegalArgumentException e) {
                throw new BizException(WarehouseErrorCode.INVALID_PARAM, "status 不合法");
            }
        }
        String finalStatus = parsedStatus;
        Long total = transferMapper.selectCount(transferWrapper(finalStatus, fromWarehouseId, toWarehouseId));
        List<StockTransfer> rows = transferMapper.selectList(
                transferWrapper(finalStatus, fromWarehouseId, toWarehouseId)
                        .orderByDesc(StockTransfer::getId)
                        .last("LIMIT " + ((long) (p - 1) * s) + "," + s));
        return new PageResultVo<>(rows.stream().map(this::toVo).toList(), total == null ? 0 : total, p, s);
    }

    /** 调出：WAIT_SHIP → IN_TRANSIT（状态 CAS + 源仓 TRANSFER_OUT，不足则整体回滚） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockTransferVo ship(Long id, Long operatorId) {
        StockTransfer existing = requireTransfer(id);
        LocalDateTime now = LocalDateTime.now();
        int affected = transferMapper.update(null, new LambdaUpdateWrapper<StockTransfer>()
                .eq(StockTransfer::getId, id)
                .eq(StockTransfer::getStatus, TransferStatus.WAIT_SHIP.name())
                .set(StockTransfer::getStatus, TransferStatus.IN_TRANSIT.name())
                .set(StockTransfer::getShippedTime, now)
                .set(StockTransfer::getOperatorId, operatorId)
                .set(StockTransfer::getUpdateBy, operatorId));
        if (affected != 1) {
            throw new BizException(WarehouseErrorCode.TRANSFER_STATUS_INVALID);
        }
        for (TransferItemRequest item : parseItems(existing.getItems())) {
            warehouseStockFacade.transferOut(existing.getFromWarehouseId(), item.skuId(), item.qty(),
                    existing.getTransferNo(), operatorId);
        }
        return toVo(transferMapper.selectById(id));
    }

    /** 入库确认：IN_TRANSIT → COMPLETED（状态 CAS + 目标仓 TRANSFER_IN） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockTransferVo receive(Long id, Long operatorId) {
        StockTransfer existing = requireTransfer(id);
        LocalDateTime now = LocalDateTime.now();
        int affected = transferMapper.update(null, new LambdaUpdateWrapper<StockTransfer>()
                .eq(StockTransfer::getId, id)
                .eq(StockTransfer::getStatus, TransferStatus.IN_TRANSIT.name())
                .set(StockTransfer::getStatus, TransferStatus.COMPLETED.name())
                .set(StockTransfer::getReceivedTime, now)
                .set(StockTransfer::getUpdateBy, operatorId));
        if (affected != 1) {
            throw new BizException(WarehouseErrorCode.TRANSFER_STATUS_INVALID);
        }
        for (TransferItemRequest item : parseItems(existing.getItems())) {
            warehouseStockFacade.transferIn(existing.getToWarehouseId(), item.skuId(), item.qty(),
                    existing.getTransferNo(), operatorId);
        }
        return toVo(transferMapper.selectById(id));
    }

    /** 取消：仅 WAIT_SHIP → CANCELLED（不动库存；IN_TRANSIT 禁止取消） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockTransferVo cancel(Long id, Long operatorId) {
        requireTransfer(id);
        int affected = transferMapper.update(null, new LambdaUpdateWrapper<StockTransfer>()
                .eq(StockTransfer::getId, id)
                .eq(StockTransfer::getStatus, TransferStatus.WAIT_SHIP.name())
                .set(StockTransfer::getStatus, TransferStatus.CANCELLED.name())
                .set(StockTransfer::getUpdateBy, operatorId));
        if (affected != 1) {
            throw new BizException(WarehouseErrorCode.TRANSFER_STATUS_INVALID);
        }
        return toVo(transferMapper.selectById(id));
    }

    private LambdaQueryWrapper<StockTransfer> transferWrapper(String status, Long fromWarehouseId, Long toWarehouseId) {
        LambdaQueryWrapper<StockTransfer> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(StockTransfer::getStatus, status);
        }
        if (fromWarehouseId != null) {
            wrapper.eq(StockTransfer::getFromWarehouseId, fromWarehouseId);
        }
        if (toWarehouseId != null) {
            wrapper.eq(StockTransfer::getToWarehouseId, toWarehouseId);
        }
        return wrapper;
    }

    private StockTransfer requireTransfer(Long id) {
        StockTransfer transfer = id == null ? null : transferMapper.selectById(id);
        if (transfer == null) {
            throw new BizException(WarehouseErrorCode.TRANSFER_NOT_FOUND);
        }
        return transfer;
    }

    private void requireWarehouse(Long warehouseId) {
        if (warehouseId == null || warehouseMapper.selectById(warehouseId) == null) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    private List<TransferItemRequest> normalizeItems(List<TransferItemRequest> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "items 不能为空");
        }
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (TransferItemRequest item : items) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(WarehouseErrorCode.INVALID_PARAM, "调拨明细不合法");
            }
            merged.merge(item.skuId(), item.qty(), Integer::sum);
        }
        for (Long skuId : merged.keySet()) {
            productSkuQueryFacade.requireSkuExists(skuId);
        }
        return merged.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new TransferItemRequest(e.getKey(), e.getValue()))
                .toList();
    }

    private List<TransferItemRequest> parseItems(String json) {
        TransferItemRequest[] arr = jsonMapper.readValue(json, TransferItemRequest[].class);
        return java.util.Arrays.stream(arr)
                .sorted(Comparator.comparing(TransferItemRequest::skuId))
                .toList();
    }

    private StockTransferVo toVo(StockTransfer t) {
        return new StockTransferVo(t.getId(), t.getTransferNo(), t.getFromWarehouseId(), t.getToWarehouseId(),
                parseItems(t.getItems()), t.getTotalQty(), t.getStatus(), t.getOperatorId(),
                t.getShippedTime(), t.getReceivedTime(), t.getRemark(), t.getCreateTime(), t.getUpdateTime());
    }
}
