package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 验收场景 4：人工改派换仓的原子性（新仓不足整体回滚）与幂等。
 */
class WarehouseReassignIntegrationTest extends WarehouseIntegrationTestSupport {

    @Autowired
    private WarehouseStockFacade stockFacade;

    @Test
    void reassignIsAtomicAndIdempotent() {
        seedWarehouse(7020, "原仓", "REGION", "330000", "330100", 0, "ENABLED");
        seedWarehouse(7021, "新仓", "REGION", "330000", "330200", 0, "ENABLED");
        seedSku(8020, "改派SKU-A");
        seedSku(8021, "改派SKU-B");
        seedStock(7020, 8020, 10, 6, 4, 0);
        seedStock(7020, 8021, 10, 4, 6, 0);
        seedStock(7021, 8020, 5, 0, 5, 0);
        seedStock(7021, 8021, 2, 0, 2, 0); // 新仓 B 仅 2，不足以锁 4
        long op = 9670L;
        List<StockItem> items = List.of(new StockItem(8020L, 3), new StockItem(8021L, 4));

        // 新仓 sku 8021 不足 → 整体回滚，原仓锁定分毫不差，且无任何流水
        BizException ex = assertThrows(BizException.class,
                () -> stockFacade.reassignOrderStock(7020L, 7021L, items, "ORD-R1", op));
        assertEquals("WAREHOUSE_409_002", ex.getErrorCode().code());
        Map<String, Object> fromA = stockRow(7020, 8020);
        assertEquals(6, intField(fromA, "locked_qty"));
        assertEquals(4, intField(fromA, "available_qty"));
        assertEquals(10, intField(fromA, "physical_qty"));
        Map<String, Object> fromB = stockRow(7020, 8021);
        assertEquals(4, intField(fromB, "locked_qty"));
        assertEquals(6, intField(fromB, "available_qty"));
        Map<String, Object> toA = stockRow(7021, 8020);
        assertEquals(0, intField(toA, "locked_qty"));
        assertEquals(5, intField(toA, "available_qty"));
        Integer logsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE biz_no = 'ORD-R1'", Integer.class);
        assertEquals(0, logsBefore);

        // 补充新仓 B 库存后改派成功
        jdbcTemplate.update("UPDATE biz_warehouse_stock SET physical_qty = 10, available_qty = 10 "
                + "WHERE warehouse_id = 7021 AND sku_id = 8021");
        stockFacade.reassignOrderStock(7020L, 7021L, items, "ORD-R1", op);

        assertEquals(3, intField(stockRow(7020, 8020), "locked_qty"));
        assertEquals(7, intField(stockRow(7020, 8020), "available_qty"));
        assertEquals(0, intField(stockRow(7020, 8021), "locked_qty"));
        assertEquals(10, intField(stockRow(7020, 8021), "available_qty"));
        assertEquals(3, intField(stockRow(7021, 8020), "locked_qty"));
        assertEquals(2, intField(stockRow(7021, 8020), "available_qty"));
        assertEquals(4, intField(stockRow(7021, 8021), "locked_qty"));
        assertEquals(6, intField(stockRow(7021, 8021), "available_qty"));

        Integer releaseLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'ORDER_RELEASE' AND biz_no = 'ORD-R1' AND warehouse_id = 7020",
                Integer.class);
        Integer lockLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'ORDER_LOCK' AND biz_no = 'ORD-R1' AND warehouse_id = 7021",
                Integer.class);
        assertEquals(2, releaseLogs);
        assertEquals(2, lockLogs);

        // 同一 bizNo 重复改派 → 幂等 no-op，库存与流水不再变化
        stockFacade.reassignOrderStock(7020L, 7021L, items, "ORD-R1", op);
        assertEquals(3, intField(stockRow(7020, 8020), "locked_qty"));
        assertEquals(3, intField(stockRow(7021, 8020), "locked_qty"));
        assertEquals(4, intField(stockRow(7021, 8021), "locked_qty"));
        Integer releaseLogsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'ORDER_RELEASE' AND biz_no = 'ORD-R1' AND warehouse_id = 7020",
                Integer.class);
        Integer lockLogsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'ORDER_LOCK' AND biz_no = 'ORD-R1' AND warehouse_id = 7021",
                Integer.class);
        assertEquals(2, releaseLogsAfter);
        assertEquals(2, lockLogsAfter);

        // A→B→A 循环改派（新 bizNo）：使用改派独立幂等命名空间，重新锁回原仓同样生效，不被旧锁库幂等键误判
        stockFacade.reassignOrderStock(7021L, 7020L, items, "ORD-R1:2", op);
        assertEquals(6, intField(stockRow(7020, 8020), "locked_qty"));
        assertEquals(4, intField(stockRow(7020, 8020), "available_qty"));
        assertEquals(4, intField(stockRow(7020, 8021), "locked_qty"));
        assertEquals(6, intField(stockRow(7020, 8021), "available_qty"));
        assertEquals(0, intField(stockRow(7021, 8020), "locked_qty"));
        assertEquals(5, intField(stockRow(7021, 8020), "available_qty"));
        assertEquals(0, intField(stockRow(7021, 8021), "locked_qty"));
        assertEquals(10, intField(stockRow(7021, 8021), "available_qty"));
        // 同一改派动作重试仍幂等（无新增流水、库存不变）
        stockFacade.reassignOrderStock(7021L, 7020L, items, "ORD-R1:2", op);
        assertEquals(6, intField(stockRow(7020, 8020), "locked_qty"));
        assertEquals(4, intField(stockRow(7020, 8021), "locked_qty"));
        Integer reassignLogs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE biz_no = 'ORD-R1:2'", Integer.class);
        assertEquals(4, reassignLogs);

        // bizNo 过长导致幂等键超过 128 字符 → 422 WAREHOUSE_422_001（而非 SQL 500）
        String longBizNo = "ORDER-NO-" + "X".repeat(80);
        BizException tooLong = assertThrows(BizException.class,
                () -> stockFacade.reassignOrderStock(7020L, 7021L, items, longBizNo, op));
        assertEquals("WAREHOUSE_422_001", tooLong.getErrorCode().code());

        // 原仓与目标仓相同 → 422 WAREHOUSE_422_002
        BizException same = assertThrows(BizException.class,
                () -> stockFacade.reassignOrderStock(7020L, 7020L, items, "ORD-R2", op));
        assertEquals("WAREHOUSE_422_002", same.getErrorCode().code());
    }
}
