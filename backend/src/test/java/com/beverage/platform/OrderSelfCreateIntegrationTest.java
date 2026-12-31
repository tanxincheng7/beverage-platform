package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.facade.OrderPaymentFacade;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1：自助下单完整链路——后端重算 4 级价/运费、忽略前端伪造金额、expectedPayableAmount 校验、
 * 赠品 0 元快照与赠品锁库、未认证/区域/MOQ/库存不足拦截与整体回滚、支付回写更新 last_order_at。
 */
class OrderSelfCreateIntegrationTest extends OrderIntegrationTestSupport {

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;

    @Test
    void selfOrderRecalculatesPricesFreightIgnoresClientAmountsAndUpdatesLastOrderAt() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9681, "13900009681", "下单老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8400, "重算测试饮料", bd("10.00"), 1);
        seedStoreSpecificPrice(9401, 8400, 9301, bd("8.50")); // 命中单店专属价
        seedStock(WH_DEFAULT, 8400, 10, 0, 10, 0);
        seedFreightTemplate(9410, "BY_AMOUNT", bd("5.00"), bd("30.00")); // 25.50 < 30 → 运费 5.00
        String token = loginAndGetToken("13900009681");

        // 前端伪造单价/金额字段被忽略；expectedPayableAmount 不一致 → 409 ORDER_409_005（尚未锁库）
        String tampered = "{\"items\":[{\"skuId\":8400,\"qty\":3,\"unitPrice\":0.01,\"lineAmount\":0.03}],"
                + "\"deliveryType\":\"OWN_DELIVERY\",\"payChannel\":\"OFFLINE_TRANSFER\",\"freightTemplateId\":9410,"
                + "\"expectedPayableAmount\":\"30.49\",\"totalAmount\":\"0.01\"}";
        HttpResponse<String> changed = postJson("/api/v1/store/orders", tampered, token);
        assertEquals(409, changed.statusCode(), changed.body());
        assertEquals("ORDER_409_005", parse(changed.body()).path("code").asText());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_order", Integer.class));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8400), "locked_qty"));

        // 正确的 expectedPayableAmount：goods=3*8.50=25.50, freight=5.00, total=30.50
        String goodJson = tampered.replace("\"expectedPayableAmount\":\"30.49\"", "\"expectedPayableAmount\":\"30.50\"");
        HttpResponse<String> created = postJson("/api/v1/store/orders", goodJson, token);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long orderId = data.path("id").asLong();
        assertEquals("WAIT_PAY", data.path("status").asText());
        assertEquals("SELF", data.path("source").asText());
        assertEquals("CASH", data.path("settlementType").asText());
        assertEquals("OFFLINE_TRANSFER", data.path("payChannel").asText());
        assertEquals("25.50", data.path("goodsAmount").asText());
        assertEquals("5.00", data.path("freightAmount").asText());
        assertEquals("30.50", data.path("totalAmount").asText());
        assertEquals(WH_DEFAULT, data.path("warehouseId").asLong());

        JsonNode item = data.path("items").get(0);
        assertEquals("NORMAL", item.path("itemType").asText());
        assertEquals("8.50", item.path("unitPrice").asText());
        assertEquals("STORE_SPECIFIC", item.path("priceType").asText());
        assertEquals("25.50", item.path("lineAmount").asText());
        assertEquals(3, item.path("qty").asInt());

        // 原子锁库
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8400), "locked_qty"));
        assertEquals(7, intField(stockRow(WH_DEFAULT, 8400), "available_qty"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type='ORDER_LOCK' AND biz_no=?",
                Integer.class, data.path("orderNo").asText()));

        // 支付回调：WAIT_PAY -> PAID_WAIT_PICK，并更新 biz_store.last_order_at
        assertNotNull(orderPaymentFacade.getOrderForPayment(orderId).totalAmount());
        orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", bd("30.50"), "TXN-1");
        JsonNode paid = parse(get("/api/v1/store/orders/" + orderId, token).body()).path("data");
        assertEquals("PAID_WAIT_PICK", paid.path("status").asText());
        assertEquals("WECHAT_JSAPI", paid.path("payChannel").asText());
        assertEquals("30.50", paid.path("paidAmount").asText());
        LocalDateTime lastOrderAt = jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = 9301", LocalDateTime.class);
        assertNotNull(lastOrderAt, "支付成功后必须更新 biz_store.last_order_at");
        assertTrue(lastOrderAt.isAfter(LocalDateTime.now().minusMinutes(5)));
    }

    @Test
    void selfOrderBlocksUnapprovedAreaMoqAndStockShortageWithFullRollback() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9682, "13900009682", "未认证老板", null);
        createOwnedStore(9302, 9682, "PENDING", "330000", "330100", "STANDARD", 1);
        createUser(9681, "13900009681", "下单老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8400, "正常SKU", bd("10.00"), 1);
        seedOrderProduct(8401, "区域禁售SKU", bd("10.00"), 1);
        seedOrderProduct(8402, "高MOQ SKU", bd("10.00"), 5);
        seedOrderProduct(8403, "少库存SKU", bd("10.00"), 1);
        seedStoreAreaRule(9402, 8401, "DENY", "330000", "330100");
        seedStock(WH_DEFAULT, 8400, 10, 0, 10, 0);
        seedStock(WH_DEFAULT, 8403, 1, 0, 1, 0);

        // 未认证门店下单 → 400 STORE_400_001
        String pendingToken = loginAndGetToken("13900009682");
        HttpResponse<String> unapproved = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8400, 1), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, null), pendingToken);
        assertEquals(400, unapproved.statusCode(), unapproved.body());
        assertEquals("STORE_400_001", parse(unapproved.body()).path("code").asText());

        String token = loginAndGetToken("13900009681");
        // 区域限售 → 422 PRODUCT_422_001
        HttpResponse<String> area = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8401, 1), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, null), token);
        assertEquals(422, area.statusCode(), area.body());
        assertEquals("PRODUCT_422_001", parse(area.body()).path("code").asText());

        // MOQ 不足 → 422 PRODUCT_422_002
        HttpResponse<String> moq = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8402, 2), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, null), token);
        assertEquals(422, moq.statusCode(), moq.body());
        assertEquals("PRODUCT_422_002", parse(moq.body()).path("code").asText());

        // 库存不足 + 多明细整体回滚：8400(充足) + 8403(qty2 > available 1) → 409 WAREHOUSE_409_002；8400 锁定不得残留
        HttpResponse<String> insufficient = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8400, 1, 8403, 2), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, null), token);
        assertEquals(409, insufficient.statusCode(), insufficient.body());
        assertEquals("WAREHOUSE_409_002", parse(insufficient.body()).path("code").asText());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_order", Integer.class));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8400), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, 8400), "available_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8403), "locked_qty"));
        assertEquals(1, intField(stockRow(WH_DEFAULT, 8403), "available_qty"));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_stock_log", Integer.class));
    }

    @Test
    void selfOrderCreatesGiftSnapshotRowAndLocksGiftStock() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9681, "13900009681", "下单老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8400, "主品饮料", bd("10.00"), 1);
        seedOrderProduct(8405, "赠品饮料", bd("24.00"), 1);
        seedStock(WH_DEFAULT, 8400, 10, 0, 10, 0);
        seedStock(WH_DEFAULT, 8405, 5, 0, 5, 0);
        seedPromoRule(9420, "BUY_X_GIFT_Y", 8400L, 8405, 2, null, 1, 1, null);
        String token = loginAndGetToken("13900009681");

        HttpResponse<String> resp = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8400, 4), "STORE_PICKUP", "OFFLINE_TRANSFER", null, null), token);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        // 买4送2（floor(4/2)=2 份）
        List<JsonNode> items = new java.util.ArrayList<>();
        data.path("items").forEach(items::add);
        assertEquals(2, items.size());
        JsonNode normal = items.stream().filter(i -> "NORMAL".equals(i.path("itemType").asText())).findFirst().orElseThrow();
        JsonNode gift = items.stream().filter(i -> "GIFT".equals(i.path("itemType").asText())).findFirst().orElseThrow();
        assertEquals("40.00", normal.path("lineAmount").asText());
        assertEquals("0.00", gift.path("unitPrice").asText());
        assertEquals("0.00", gift.path("lineAmount").asText());
        assertEquals("24.00", gift.path("giftRefPrice").asText());
        assertEquals(9420L, gift.path("giftRuleId").asLong());
        assertEquals(2, gift.path("qty").asInt());
        assertEquals("40.00", data.path("goodsAmount").asText());
        assertEquals("48.00", data.path("giftRefAmount").asText());
        assertEquals("40.00", data.path("totalAmount").asText());

        // 主品与赠品一并锁库
        assertEquals(4, intField(stockRow(WH_DEFAULT, 8400), "locked_qty"));
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8405), "locked_qty"));
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8405), "available_qty"));
        assertNotEquals(0L, orderIdFrom(resp.body()));
    }
}
