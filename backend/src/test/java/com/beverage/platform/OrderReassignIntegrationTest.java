package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.facade.OrderPaymentFacade;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 5：人工改派换仓（含 A→B→A 两次改派生成不同 reassign 序号单号）、目标仓缺货整体回滚、非 PAID_WAIT_PICK 拒绝。
 */
class OrderReassignIntegrationTest extends OrderIntegrationTestSupport {

    private static final long OWNER = 9681;
    private static final long STORE = 9301;
    private static final long WH_A = 7001;
    private static final long WH_B = 7002;
    private static final long WH_EMPTY = 7003;
    private static final long WH_DISABLED = 7004;
    private static final long WAREHOUSE_USER = 9680;

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;

    private long createPaidOrder(String ownerToken, long skuId, int qty) throws Exception {
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(skuId, qty), "OWN_DELIVERY", "WECHAT_JSAPI", null, null), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long orderId = data.path("id").asLong();
        orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", new java.math.BigDecimal(data.path("totalAmount").asText()), "RA-" + orderId);
        return orderId;
    }

    @Test
    void reassignMovesLockedStockAtomicallyTwiceAndRollsBackOnShortage() throws Exception {
        seedWarehouse(WH_A, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        seedWarehouse(WH_B, "目标区域仓", "REGION", "330000", "330200", 0, "ENABLED");
        seedWarehouse(WH_EMPTY, "缺货区域仓", "REGION", "330000", "330300", 0, "ENABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createUser(WAREHOUSE_USER, "13900009680", "仓库操作员", null, "WAREHOUSE");
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8600, "改派饮料", bd("10.00"), 1);
        seedStock(WH_A, 8600, 10, 0, 10, 0);
        seedStock(WH_B, 8600, 6, 0, 6, 0);
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");

        // 订单 1（qty=3）默认选仓 A → 支付 → PAID_WAIT_PICK
        long order1 = createPaidOrder(ownerToken, 8600, 3);
        String orderNo1 = parse(get("/api/v1/store/orders/" + order1, ownerToken).body()).path("data").path("orderNo").asText();
        assertEquals(3, intField(stockRow(WH_A, 8600), "locked_qty"));
        assertEquals(7, intField(stockRow(WH_A, 8600), "available_qty"));

        // 第一次改派 A → B：reassign_seq=1，生成唯一单号 orderNo:reassign:1
        HttpResponse<String> r1 = postJson("/api/v1/admin/orders/" + order1 + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_B + "}", whToken);
        assertEquals(200, r1.statusCode(), r1.body());
        JsonNode d1 = parse(r1.body()).path("data");
        assertEquals(WH_B, d1.path("warehouseId").asLong());
        assertEquals(1, d1.path("reassignSeq").asInt());
        assertEquals(0, intField(stockRow(WH_A, 8600), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_A, 8600), "available_qty"));
        assertEquals(3, intField(stockRow(WH_B, 8600), "locked_qty"));
        assertEquals(3, intField(stockRow(WH_B, 8600), "available_qty"));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE biz_no = ?", Integer.class, orderNo1 + ":reassign:1"));

        // 第二次改派 B → A：reassign_seq=2，单号不同，库存精确迁回
        HttpResponse<String> r2 = postJson("/api/v1/admin/orders/" + order1 + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_A + "}", whToken);
        assertEquals(200, r2.statusCode(), r2.body());
        JsonNode d2 = parse(r2.body()).path("data");
        assertEquals(WH_A, d2.path("warehouseId").asLong());
        assertEquals(2, d2.path("reassignSeq").asInt());
        assertEquals(3, intField(stockRow(WH_A, 8600), "locked_qty"));
        assertEquals(7, intField(stockRow(WH_A, 8600), "available_qty"));
        assertEquals(0, intField(stockRow(WH_B, 8600), "locked_qty"));
        assertEquals(6, intField(stockRow(WH_B, 8600), "available_qty"));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE biz_no = ?", Integer.class, orderNo1 + ":reassign:2"));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT biz_no) FROM biz_stock_log WHERE biz_no LIKE ?", Integer.class, orderNo1 + ":reassign:%"));

        // 同仓改派 → 422 WAREHOUSE_422_002
        HttpResponse<String> same = postJson("/api/v1/admin/orders/" + order1 + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_A + "}", whToken);
        assertEquals(422, same.statusCode(), same.body());
        assertEquals("WAREHOUSE_422_002", parse(same.body()).path("code").asText());

        // 目标仓缺货整体回滚：订单 2（qty=4）默认仓 A（A 剩 7 可锁 4 → locked 7/avail 3），改派到无库存 WH_EMPTY → 409
        long order2 = createPaidOrder(ownerToken, 8600, 4);
        assertEquals(7, intField(stockRow(WH_A, 8600), "locked_qty"));
        assertEquals(3, intField(stockRow(WH_A, 8600), "available_qty"));
        HttpResponse<String> failed = postJson("/api/v1/admin/orders/" + order2 + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_EMPTY + "}", whToken);
        assertEquals(409, failed.statusCode(), failed.body());
        assertEquals("WAREHOUSE_409_002", parse(failed.body()).path("code").asText());
        JsonNode order2Data = parse(get("/api/v1/admin/orders/" + order2, whToken).body()).path("data");
        assertEquals(WH_A, order2Data.path("warehouseId").asLong(), "改派失败 warehouse_id 必须回滚不变");
        assertEquals(0, order2Data.path("reassignSeq").asInt(), "改派失败 reassign_seq 必须回滚");
        assertEquals(7, intField(stockRow(WH_A, 8600), "locked_qty"));
        assertEquals(3, intField(stockRow(WH_A, 8600), "available_qty"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_warehouse_stock WHERE warehouse_id = ? AND sku_id = 8600",
                Integer.class, WH_EMPTY));

        // 非 PAID_WAIT_PICK 阶段拒绝改派：订单 1 开始配货后（PICKING）改派 → 409 ORDER_409_001
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + order1 + "/start-picking", whToken).statusCode());
        HttpResponse<String> afterPick = postJson("/api/v1/admin/orders/" + order1 + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_B + "}", whToken);
        assertEquals(409, afterPick.statusCode(), afterPick.body());
        assertEquals("ORDER_409_001", parse(afterPick.body()).path("code").asText());
    }

    @Test
    void reassignRejectsDisabledTargetWarehouseWithoutStockChange() throws Exception {
        seedWarehouse(WH_A, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        seedWarehouse(WH_DISABLED, "停用区域仓", "REGION", "330000", "330900", 0, "DISABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createUser(WAREHOUSE_USER, "13900009680", "仓库操作员", null, "WAREHOUSE");
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8601, "停用仓改派饮料", bd("10.00"), 1);
        seedStock(WH_A, 8601, 10, 0, 10, 0);
        seedStock(WH_DISABLED, 8601, 5, 0, 5, 0);
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");

        long orderId = createPaidOrder(ownerToken, 8601, 2);
        assertEquals(2, intField(stockRow(WH_A, 8601), "locked_qty"));

        HttpResponse<String> rejected = postJson("/api/v1/admin/orders/" + orderId + "/reassign-warehouse",
                "{\"warehouseId\":" + WH_DISABLED + "}", whToken);
        assertEquals(404, rejected.statusCode(), rejected.body());
        assertEquals("WAREHOUSE_404_001", parse(rejected.body()).path("code").asText());

        JsonNode data = parse(get("/api/v1/admin/orders/" + orderId, whToken).body()).path("data");
        assertEquals(WH_A, data.path("warehouseId").asLong(), "停用仓改派被拒后 warehouse_id 不变");
        assertEquals(0, data.path("reassignSeq").asInt(), "停用仓改派被拒后 reassign_seq 不变");
        assertEquals(2, intField(stockRow(WH_A, 8601), "locked_qty"));
        assertEquals(8, intField(stockRow(WH_A, 8601), "available_qty"));
        assertEquals(0, intField(stockRow(WH_DISABLED, 8601), "locked_qty"));
        assertEquals(5, intField(stockRow(WH_DISABLED, 8601), "available_qty"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE biz_no LIKE ?", Integer.class,
                data.path("orderNo").asText() + ":reassign:%"));
    }
}
