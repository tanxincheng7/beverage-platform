package com.beverage.platform.warehouse.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.StockLogType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.warehouse.entity.StockLog;
import com.beverage.platform.warehouse.entity.WarehouseStock;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.StockSnapshot;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;
import com.beverage.platform.warehouse.mapper.StockLogMapper;
import com.beverage.platform.warehouse.mapper.WarehouseMapper;
import com.beverage.platform.warehouse.mapper.WarehouseStockMapper;

/**
 * 分仓独立库存原子操作引擎：
 * - 所有库存变动均以单条条件 UPDATE 并校验 affected == 1（CAS），禁止先 SELECT 再 UPDATE；
 * - 每次变动写 biz_stock_log（idempotent_key 唯一），同一幂等键重复调用为幂等 no-op；
 * - 批量与改派按 (warehouseId ASC, skuId ASC) 确定性排序执行，规避死锁。
 */
@Service
public class WarehouseStockFacadeImpl implements WarehouseStockFacade {

    private static final String BIZ_TYPE_ORDER = "ORDER";
    private static final String BIZ_TYPE_PURCHASE = "PURCHASE";
    private static final String BIZ_TYPE_RETURN = "RETURN";
    private static final String BIZ_TYPE_TRANSFER = "TRANSFER";
    private static final String BIZ_TYPE_ADJUST = "ADJUST";

    private final WarehouseMapper warehouseMapper;
    private final WarehouseStockMapper stockMapper;
    private final StockLogMapper stockLogMapper;
    private final ProductSkuQueryFacade productSkuQueryFacade;

    public WarehouseStockFacadeImpl(WarehouseMapper warehouseMapper,
                                    WarehouseStockMapper stockMapper,
                                    StockLogMapper stockLogMapper,
                                    ProductSkuQueryFacade productSkuQueryFacade) {
        this.warehouseMapper = warehouseMapper;
        this.stockMapper = stockMapper;
        this.stockLogMapper = stockLogMapper;
        this.productSkuQueryFacade = productSkuQueryFacade;
    }

    private record Op(long warehouseId, long skuId, int qty, boolean lockOp, String key) {
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot purchaseIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doIncrease(warehouseId, skuId, qty, bizNo, operatorId, remark,
                StockLogType.PURCHASE_IN, BIZ_TYPE_PURCHASE, false);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot lockStock(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doLock(warehouseId, skuId, qty, bizNo, operatorId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot releaseStock(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doRelease(warehouseId, skuId, qty, bizNo, operatorId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot deductOut(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doDeductOut(warehouseId, skuId, qty, bizNo, operatorId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot returnGoodIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doIncrease(warehouseId, skuId, qty, bizNo, operatorId, remark,
                StockLogType.RETURN_GOOD_IN, BIZ_TYPE_RETURN, false);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot returnScrapIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark) {
        validateBasic(warehouseId, skuId, qty, bizNo);
        return doIncrease(warehouseId, skuId, qty, bizNo, operatorId, remark,
                StockLogType.RETURN_SCRAP_IN, BIZ_TYPE_RETURN, true);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockSnapshot adjustStock(Long warehouseId, Long skuId, int deltaQty, String bizNo, Long operatorId, String remark) {
        if (deltaQty == 0) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "deltaQty 不能为 0");
        }
        validateWarehouseSkuBizNo(warehouseId, skuId, bizNo);
        String key = buildKey(StockLogType.ADJUST, bizNo, warehouseId, skuId);
        if (alreadyProcessed(key)) {
            return snapshot(warehouseId, skuId);
        }
        int affected = stockMapper.adjustStock(warehouseId, skuId, deltaQty);
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return snapshot(warehouseId, skuId);
            }
            throw new BizException(WarehouseErrorCode.STOCK_ADJUST_INVALID);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        int beforePhysical = after.physicalQty() - deltaQty;
        writeLog(warehouseId, skuId, StockLogType.ADJUST, deltaQty, beforePhysical, after.physicalQty(),
                BIZ_TYPE_ADJUST, bizNo, operatorId, remark, key);
        return after;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void lockStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId) {
        List<StockItem> sorted = validateAndMergeItems(warehouseId, items, bizNo);
        for (StockItem item : sorted) {
            doLock(warehouseId, item.skuId(), item.qty(), bizNo, operatorId);
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void releaseStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId) {
        List<StockItem> sorted = validateAndMergeItems(warehouseId, items, bizNo);
        for (StockItem item : sorted) {
            doRelease(warehouseId, item.skuId(), item.qty(), bizNo, operatorId);
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deductOutStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId) {
        List<StockItem> sorted = validateAndMergeItems(warehouseId, items, bizNo);
        for (StockItem item : sorted) {
            doDeductOut(warehouseId, item.skuId(), item.qty(), bizNo, operatorId);
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reassignOrderStock(Long fromWarehouseId, Long toWarehouseId, List<StockItem> items, String bizNo, Long operatorId) {
        if (fromWarehouseId == null || toWarehouseId == null || fromWarehouseId.equals(toWarehouseId)) {
            throw new BizException(WarehouseErrorCode.SAME_WAREHOUSE);
        }
        checkBizNo(bizNo);
        requireWarehouse(fromWarehouseId);
        requireWarehouse(toWarehouseId);
        List<StockItem> merged = mergeCheckedItems(items);
        for (StockItem item : merged) {
            productSkuQueryFacade.requireSkuExists(item.skuId());
        }
        List<Op> ops = new ArrayList<>();
        for (StockItem item : merged) {
            ops.add(new Op(fromWarehouseId, item.skuId(), item.qty(), false,
                    buildReassignKey("RELEASE", bizNo, fromWarehouseId, toWarehouseId, item.skuId())));
            ops.add(new Op(toWarehouseId, item.skuId(), item.qty(), true,
                    buildReassignKey("LOCK", bizNo, fromWarehouseId, toWarehouseId, item.skuId())));
        }
        ops.sort(Comparator.comparingLong(Op::warehouseId).thenComparingLong(Op::skuId));
        for (Op op : ops) {
            if (op.lockOp()) {
                doLockWithKey(op.warehouseId(), op.skuId(), op.qty(), bizNo, operatorId, op.key());
            } else {
                doReleaseWithKey(op.warehouseId(), op.skuId(), op.qty(), bizNo, operatorId, op.key());
            }
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void transferOut(Long warehouseId, Long skuId, int qty, String transferNo, Long operatorId) {
        validateBasic(warehouseId, skuId, qty, transferNo);
        String key = buildKey(StockLogType.TRANSFER_OUT, transferNo, warehouseId, skuId);
        if (alreadyProcessed(key)) {
            return;
        }
        int affected = stockMapper.transferOut(warehouseId, skuId, qty);
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return;
            }
            throw new BizException(WarehouseErrorCode.STOCK_INSUFFICIENT);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        writeLog(warehouseId, skuId, StockLogType.TRANSFER_OUT, -qty, after.physicalQty() + qty, after.physicalQty(),
                BIZ_TYPE_TRANSFER, transferNo, operatorId, null, key);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void transferIn(Long warehouseId, Long skuId, int qty, String transferNo, Long operatorId) {
        validateBasic(warehouseId, skuId, qty, transferNo);
        String key = buildKey(StockLogType.TRANSFER_IN, transferNo, warehouseId, skuId);
        if (alreadyProcessed(key)) {
            return;
        }
        int affected = stockMapper.increasePhysicalAndAvailable(warehouseId, skuId, qty);
        if (affected != 1) {
            ensureRow(warehouseId, skuId);
            affected = stockMapper.increasePhysicalAndAvailable(warehouseId, skuId, qty);
        }
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return;
            }
            throw new BizException(WarehouseErrorCode.STOCK_CONCURRENT_CONFLICT);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        writeLog(warehouseId, skuId, StockLogType.TRANSFER_IN, qty, after.physicalQty() - qty, after.physicalQty(),
                BIZ_TYPE_TRANSFER, transferNo, operatorId, null, key);
    }

    @Override
    public StockSnapshot getStock(Long warehouseId, Long skuId) {
        if (warehouseId == null || skuId == null) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM);
        }
        return snapshot(warehouseId, skuId);
    }

    // ==================== internal op ====================

    private StockSnapshot doIncrease(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId,
                                     String remark, StockLogType logType, String bizType, boolean scrapOnly) {
        String key = buildKey(logType, bizNo, warehouseId, skuId);
        if (alreadyProcessed(key)) {
            return snapshot(warehouseId, skuId);
        }
        int affected;
        if (scrapOnly) {
            affected = stockMapper.increaseScrap(warehouseId, skuId, qty);
            if (affected != 1) {
                ensureRow(warehouseId, skuId);
                affected = stockMapper.increaseScrap(warehouseId, skuId, qty);
            }
        } else {
            affected = stockMapper.increasePhysicalAndAvailable(warehouseId, skuId, qty);
            if (affected != 1) {
                ensureRow(warehouseId, skuId);
                affected = stockMapper.increasePhysicalAndAvailable(warehouseId, skuId, qty);
            }
        }
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return snapshot(warehouseId, skuId);
            }
            throw new BizException(WarehouseErrorCode.STOCK_CONCURRENT_CONFLICT);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        if (scrapOnly) {
            String logRemark = appendRemark("scrapQty=" + qty, remark);
            writeLog(warehouseId, skuId, logType, 0, after.physicalQty(), after.physicalQty(),
                    bizType, bizNo, operatorId, logRemark, key);
        } else {
            writeLog(warehouseId, skuId, logType, qty, after.physicalQty() - qty, after.physicalQty(),
                    bizType, bizNo, operatorId, remark, key);
        }
        return after;
    }

    private StockSnapshot doLock(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        return doLockWithKey(warehouseId, skuId, qty, bizNo, operatorId,
                buildKey(StockLogType.ORDER_LOCK, bizNo, warehouseId, skuId));
    }

    private StockSnapshot doLockWithKey(Long warehouseId, Long skuId, int qty, String bizNo,
                                        Long operatorId, String key) {
        if (alreadyProcessed(key)) {
            return snapshot(warehouseId, skuId);
        }
        int affected = stockMapper.lockStock(warehouseId, skuId, qty);
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return snapshot(warehouseId, skuId);
            }
            throw new BizException(WarehouseErrorCode.STOCK_INSUFFICIENT);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        writeLog(warehouseId, skuId, StockLogType.ORDER_LOCK, 0, after.physicalQty(), after.physicalQty(),
                BIZ_TYPE_ORDER, bizNo, operatorId, "qty=" + qty, key);
        return after;
    }

    private StockSnapshot doRelease(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        return doReleaseWithKey(warehouseId, skuId, qty, bizNo, operatorId,
                buildKey(StockLogType.ORDER_RELEASE, bizNo, warehouseId, skuId));
    }

    private StockSnapshot doReleaseWithKey(Long warehouseId, Long skuId, int qty, String bizNo,
                                           Long operatorId, String key) {
        if (alreadyProcessed(key)) {
            return snapshot(warehouseId, skuId);
        }
        int affected = stockMapper.releaseStock(warehouseId, skuId, qty);
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return snapshot(warehouseId, skuId);
            }
            throw new BizException(WarehouseErrorCode.LOCK_NOT_ENOUGH);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        writeLog(warehouseId, skuId, StockLogType.ORDER_RELEASE, 0, after.physicalQty(), after.physicalQty(),
                BIZ_TYPE_ORDER, bizNo, operatorId, "qty=" + qty, key);
        return after;
    }

    private StockSnapshot doDeductOut(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId) {
        String key = buildKey(StockLogType.ORDER_OUT, bizNo, warehouseId, skuId);
        if (alreadyProcessed(key)) {
            return snapshot(warehouseId, skuId);
        }
        int affected = stockMapper.deductOut(warehouseId, skuId, qty);
        if (affected != 1) {
            if (alreadyProcessed(key)) {
                return snapshot(warehouseId, skuId);
            }
            throw new BizException(WarehouseErrorCode.LOCK_NOT_ENOUGH);
        }
        StockSnapshot after = snapshot(warehouseId, skuId);
        writeLog(warehouseId, skuId, StockLogType.ORDER_OUT, -qty, after.physicalQty() + qty, after.physicalQty(),
                BIZ_TYPE_ORDER, bizNo, operatorId, null, key);
        return after;
    }

    private void writeLog(Long warehouseId, Long skuId, StockLogType logType, int changeQty,
                          int beforeQty, int afterQty, String bizType, String bizNo,
                          Long operatorId, String remark, String idempotentKey) {
        StockLog log = new StockLog();
        log.setId(IdWorker.getId());
        log.setWarehouseId(warehouseId);
        log.setSkuId(skuId);
        log.setLogType(logType.name());
        log.setChangeQty(changeQty);
        log.setBeforeQty(beforeQty);
        log.setAfterQty(afterQty);
        log.setBizType(bizType);
        log.setBizNo(bizNo);
        log.setOperatorId(operatorId);
        log.setRemark(remark);
        log.setIdempotentKey(idempotentKey);
        try {
            stockLogMapper.insert(log);
        } catch (DuplicateKeyException e) {
            // 同一幂等键并发重复执行：唯一键冲突使整个事务回滚，不产生重复扣减
            throw new BizException(WarehouseErrorCode.STOCK_CONCURRENT_CONFLICT);
        }
    }

    private static final int MAX_IDEMPOTENT_KEY_LENGTH = 128;

    private String buildKey(StockLogType logType, String bizNo, Long warehouseId, Long skuId) {
        return checkKeyLength("stock:" + logType.name() + ":" + bizNo + ":" + warehouseId + ":" + skuId);
    }

    /** 改派换仓独立幂等键命名空间（含 fromWh/toWh），需调用方保证同一订单多次改派时 bizNo 唯一（如 orderNo:seq） */
    private String buildReassignKey(String op, String bizNo, Long fromWarehouseId, Long toWarehouseId, Long skuId) {
        return checkKeyLength("stock:REASSIGN_" + op + ":" + bizNo + ":" + fromWarehouseId + ":" + toWarehouseId + ":" + skuId);
    }

    /** biz_stock_log.biz_no 为 VARCHAR(64)，入口校验避免落到 SQL DataIntegrityViolation */
    private void checkBizNo(String bizNo) {
        if (bizNo == null || bizNo.isBlank()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "bizNo 不能为空");
        }
        if (bizNo.length() > 64) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "bizNo 不能超过 64 字符");
        }
    }

    /** biz_stock_log.idempotent_key 为 VARCHAR(128)，超长在入口处以契约错误码拒绝而非落到 SQL 500 */
    private String checkKeyLength(String key) {
        if (key.length() > MAX_IDEMPOTENT_KEY_LENGTH) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "bizNo 过长，幂等键超过 128 字符");
        }
        return key;
    }

    private boolean alreadyProcessed(String idempotentKey) {
        Long count = stockLogMapper.selectCount(new LambdaQueryWrapper<StockLog>()
                .eq(StockLog::getIdempotentKey, idempotentKey));
        return count != null && count > 0;
    }

    private void ensureRow(Long warehouseId, Long skuId) {
        stockMapper.ensureRow(IdWorker.getId(), warehouseId, skuId);
    }

    private StockSnapshot snapshot(Long warehouseId, Long skuId) {
        WarehouseStock stock = stockMapper.selectOne(new LambdaQueryWrapper<WarehouseStock>()
                .eq(WarehouseStock::getWarehouseId, warehouseId)
                .eq(WarehouseStock::getSkuId, skuId)
                .last("LIMIT 1"));
        if (stock == null) {
            throw new BizException(WarehouseErrorCode.STOCK_NOT_FOUND);
        }
        return new StockSnapshot(warehouseId, skuId, stock.getPhysicalQty(), stock.getLockedQty(),
                stock.getAvailableQty(), stock.getScrapQty());
    }

    private void validateBasic(Long warehouseId, Long skuId, int qty, String bizNo) {
        if (qty <= 0) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "qty 必须大于 0");
        }
        validateWarehouseSkuBizNo(warehouseId, skuId, bizNo);
    }

    private void validateWarehouseSkuBizNo(Long warehouseId, Long skuId, String bizNo) {
        if (warehouseId == null || skuId == null) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM);
        }
        checkBizNo(bizNo);
        requireWarehouse(warehouseId);
        productSkuQueryFacade.requireSkuExists(skuId);
    }

    private void requireWarehouse(Long warehouseId) {
        if (warehouseId == null || warehouseMapper.selectById(warehouseId) == null) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND);
        }
    }

    private List<StockItem> validateAndMergeItems(Long warehouseId, List<StockItem> items, String bizNo) {
        checkBizNo(bizNo);
        requireWarehouse(warehouseId);
        List<StockItem> merged = mergeCheckedItems(items);
        for (StockItem item : merged) {
            productSkuQueryFacade.requireSkuExists(item.skuId());
        }
        return merged;
    }

    /** 校验并合并重复 skuId，返回按 skuId 升序排序的明细 */
    private List<StockItem> mergeCheckedItems(List<StockItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "items 不能为空");
        }
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (StockItem item : items) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(WarehouseErrorCode.INVALID_PARAM, "明细不合法");
            }
            merged.merge(item.skuId(), item.qty(), Integer::sum);
        }
        List<StockItem> result = new ArrayList<>();
        merged.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> result.add(new StockItem(e.getKey(), e.getValue())));
        return result;
    }

    private String appendRemark(String base, String extra) {
        if (extra == null || extra.isBlank()) {
            return base;
        }
        return base + ";" + extra.trim();
    }
}
