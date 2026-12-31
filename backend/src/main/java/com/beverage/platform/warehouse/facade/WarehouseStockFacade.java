package com.beverage.platform.warehouse.facade;

import java.util.List;

/**
 * 分仓独立库存原子操作 Facade（全部条件 UPDATE + 校验 affected==1 + biz_stock_log 唯一幂等键）。
 * 涉及多 (warehouseId, skuId) 的批量操作按 (warehouseId ASC, skuId ASC) 确定性排序防死锁。
 */
public interface WarehouseStockFacade {

    StockSnapshot purchaseIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark);

    StockSnapshot lockStock(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId);

    StockSnapshot releaseStock(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId);

    StockSnapshot deductOut(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId);

    StockSnapshot returnGoodIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark);

    /** 退回报损隔离库：仅增加 scrap_qty（不动 physical/available） */
    StockSnapshot returnScrapIn(Long warehouseId, Long skuId, int qty, String bizNo, Long operatorId, String remark);

    /** 盘点调整：delta != 0，严禁导致 physical < locked 或 available < 0 */
    StockSnapshot adjustStock(Long warehouseId, Long skuId, int deltaQty, String bizNo, Long operatorId, String remark);

    void lockStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId);

    void releaseStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId);

    void deductOutStocks(Long warehouseId, List<StockItem> items, String bizNo, Long operatorId);

    /**
     * 人工改派换仓：单事务内按 (warehouseId ASC, skuId ASC) 排序执行“原仓释放锁定 + 新仓锁库”，任一不足整体回滚。
     */
    void reassignOrderStock(Long fromWarehouseId, Long toWarehouseId, List<StockItem> items, String bizNo, Long operatorId);

    /** 调拨调出（源仓）：physical -= qty, available -= qty，记 TRANSFER_OUT（幂等键含 transferNo 与源仓） */
    void transferOut(Long warehouseId, Long skuId, int qty, String transferNo, Long operatorId);

    /** 调拨调入（目标仓）：physical += qty, available += qty，记 TRANSFER_IN（幂等键含 transferNo 与目标仓） */
    void transferIn(Long warehouseId, Long skuId, int qty, String transferNo, Long operatorId);

    StockSnapshot getStock(Long warehouseId, Long skuId);
}
