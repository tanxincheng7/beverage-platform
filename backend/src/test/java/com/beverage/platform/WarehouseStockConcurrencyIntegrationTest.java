package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.facade.StockSnapshot;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 验收场景 2、3：12 线程并发抢锁防超卖（真实 MySQL 行锁/条件 UPDATE）；库存全生命周期与幂等。
 */
class WarehouseStockConcurrencyIntegrationTest extends WarehouseIntegrationTestSupport {

    @Autowired
    private WarehouseStockFacade stockFacade;

    @Test
    void twelveThreadsLockThreeBoxes_concurrentOversellPrevention() throws Exception {
        seedWarehouse(7010, "并发测试仓", "REGION", "330000", "330100", 0, "ENABLED");
        seedSku(8010, "并发抢购饮料");
        seedStock(7010, 8010, 10, 0, 10, 0);

        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        stockFacade.lockStock(7010L, 8010L, 3, "CONC-" + idx, 9670L);
                        return "OK";
                    } catch (BizException e) {
                        return e.getErrorCode().code();
                    }
                }));
            }
            assertEquals(true, ready.await(10, TimeUnit.SECONDS), "并发线程未全部就绪");
            start.countDown();
            int success = 0;
            int insufficient = 0;
            for (Future<String> future : futures) {
                String result = future.get(30, TimeUnit.SECONDS);
                if ("OK".equals(result)) {
                    success++;
                } else if ("WAREHOUSE_409_002".equals(result)) {
                    insufficient++;
                }
            }
            assertEquals(3, success, "恰好 3 个线程锁库成功");
            assertEquals(9, insufficient, "其余 9 个线程应返回 WAREHOUSE_409_002 可用库存不足");
        } finally {
            pool.shutdownNow();
        }

        Map<String, Object> row = stockRow(7010, 8010);
        assertEquals(10, intField(row, "physical_qty"));
        assertEquals(9, intField(row, "locked_qty"));
        assertEquals(1, intField(row, "available_qty"));
        assertEquals(0, intField(row, "scrap_qty"));
        Integer lockLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'ORDER_LOCK' AND biz_no LIKE 'CONC-%'",
                Integer.class);
        assertEquals(3, lockLogs, "biz_stock_log 恰有 3 条 ORDER_LOCK");
    }

    @Test
    void stockLifecycleIdempotencyScrapAndAdjustInvariant() {
        seedWarehouse(7011, "生命周期仓", "REGION", "330000", "330100", 0, "ENABLED");
        seedSku(8011, "生命周期饮料");
        long op = 9670L;

        // 入库幂等：同一 bizNo 调用两次只加一次
        StockSnapshot s1 = stockFacade.purchaseIn(7011L, 8011L, 10, "PUR-1", op, "期初入库");
        assertEquals(10, s1.physicalQty());
        StockSnapshot s1Again = stockFacade.purchaseIn(7011L, 8011L, 10, "PUR-1", op, "期初入库");
        assertEquals(10, s1Again.physicalQty());
        assertEquals(1, countLog("PURCHASE_IN", "PUR-1"));

        // 锁库幂等
        StockSnapshot locked = stockFacade.lockStock(7011L, 8011L, 4, "LCK-1", op);
        assertEquals(4, locked.lockedQty());
        assertEquals(6, locked.availableQty());
        StockSnapshot lockedAgain = stockFacade.lockStock(7011L, 8011L, 4, "LCK-1", op);
        assertEquals(4, lockedAgain.lockedQty());
        assertEquals(1, countLog("ORDER_LOCK", "LCK-1"));

        // 出库幂等
        StockSnapshot out = stockFacade.deductOut(7011L, 8011L, 4, "OUT-1", op);
        assertEquals(6, out.physicalQty());
        assertEquals(0, out.lockedQty());
        StockSnapshot outAgain = stockFacade.deductOut(7011L, 8011L, 4, "OUT-1", op);
        assertEquals(6, outAgain.physicalQty());
        assertEquals(1, countLog("ORDER_OUT", "OUT-1"));

        // 锁库 -> 释放幂等
        stockFacade.lockStock(7011L, 8011L, 2, "LCK-2", op);
        StockSnapshot released = stockFacade.releaseStock(7011L, 8011L, 2, "LCK-2", op);
        assertEquals(0, released.lockedQty());
        assertEquals(6, released.availableQty());
        StockSnapshot releasedAgain = stockFacade.releaseStock(7011L, 8011L, 2, "LCK-2", op);
        assertEquals(0, releasedAgain.lockedQty());
        assertEquals(6, releasedAgain.availableQty());
        assertEquals(1, countLog("ORDER_RELEASE", "LCK-2"));

        // 退货良品入库（幂等）：physical + qty, available + qty
        StockSnapshot good = stockFacade.returnGoodIn(7011L, 8011L, 3, "RET-1", op, "良品退货");
        assertEquals(9, good.physicalQty());
        assertEquals(9, good.availableQty());
        stockFacade.returnGoodIn(7011L, 8011L, 3, "RET-1", op, "良品退货");
        assertEquals(9, stockFacade.getStock(7011L, 8011L).physicalQty());
        assertEquals(1, countLog("RETURN_GOOD_IN", "RET-1"));

        // 退货报损隔离（幂等）：仅 scrap_qty 增加，不动 physical/available
        StockSnapshot scrap = stockFacade.returnScrapIn(7011L, 8011L, 2, "RET-2", op, "破损隔离");
        assertEquals(2, scrap.scrapQty());
        assertEquals(9, scrap.physicalQty());
        assertEquals(9, scrap.availableQty());
        stockFacade.returnScrapIn(7011L, 8011L, 2, "RET-2", op, "破损隔离");
        StockSnapshot afterScrap = stockFacade.getStock(7011L, 8011L);
        assertEquals(2, afterScrap.scrapQty());
        assertEquals(9, afterScrap.physicalQty());
        assertEquals(9, afterScrap.availableQty());
        assertEquals(1, countLog("RETURN_SCRAP_IN", "RET-2"));

        // 盘点调整：锁 5 后 physical=9 locked=5 available=4；delta=-5 将导致 physical=4 < locked=5 → 拒绝
        stockFacade.lockStock(7011L, 8011L, 5, "LCK-3", op);
        BizException adjustInvalid = org.junit.jupiter.api.Assertions.assertThrows(BizException.class,
                () -> stockFacade.adjustStock(7011L, 8011L, -5, "ADJ-1", op, "盘亏"));
        assertEquals("WAREHOUSE_409_009", adjustInvalid.getErrorCode().code());
        Map<String, Object> unchanged = stockRow(7011, 8011);
        assertEquals(9, intField(unchanged, "physical_qty"));
        assertEquals(5, intField(unchanged, "locked_qty"));
        assertEquals(4, intField(unchanged, "available_qty"));

        // delta=-4 → physical=5, locked=5, available=0；同一 bizNo 重复调用幂等
        StockSnapshot adjusted = stockFacade.adjustStock(7011L, 8011L, -4, "ADJ-2", op, "盘亏合法");
        assertEquals(5, adjusted.physicalQty());
        assertEquals(5, adjusted.lockedQty());
        assertEquals(0, adjusted.availableQty());
        StockSnapshot adjustedAgain = stockFacade.adjustStock(7011L, 8011L, -4, "ADJ-2", op, "盘亏合法");
        assertEquals(5, adjustedAgain.physicalQty());
        assertEquals(1, countLog("ADJUST", "ADJ-2"));

        // 库存不足锁库
        BizException insufficient = org.junit.jupiter.api.Assertions.assertThrows(BizException.class,
                () -> stockFacade.lockStock(7011L, 8011L, 10, "LCK-X", op));
        assertEquals("WAREHOUSE_409_002", insufficient.getErrorCode().code());
    }

    private int countLog(String logType, String bizNo) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = ? AND biz_no = ?",
                Integer.class, logType, bizNo);
        return count == null ? 0 : count;
    }
}
