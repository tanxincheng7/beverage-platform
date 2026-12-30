package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Task 1.6：买 10 箱正常可乐（is_gift_only=0）送 1 箱同款正常可乐——可正常下单，
 * 订单同时生成 NORMAL 主品行与同 SKU 的 GIFT 0 元行，库存按 10+1 合并锁定。
 */
class OrderSameSkuGiftIntegrationTest extends OrderIntegrationTestSupport {

    @Test
    void normalSkuCanBeBoughtAndGiftedToItselfInOneOrder() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9681, "13900009681", "下单老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8500, "正常可乐", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8500, 50, 0, 50, 0);
        // 买 10 箱送 1 箱同款正常可乐（mainSkuId 空=适用全部主品，赠品 SKU 与主品相同且 is_gift_only=0）
        seedPromoRule(9481, "BUY_X_GIFT_Y", null, 8500, 10, null, 1, 0, null);
        String token = loginAndGetToken("13900009681");

        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8500, 10), "OWN_DELIVERY", "WECHAT_JSAPI", null, "100.00"), token);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        assertEquals("WAIT_PAY", data.path("status").asText());
        assertEquals("100.00", data.path("goodsAmount").asText());
        assertEquals("100.00", data.path("totalAmount").asText());
        assertEquals("10.00", data.path("giftRefAmount").asText());
        assertEquals(2, data.path("items").size());

        int normalCount = 0;
        int giftCount = 0;
        for (JsonNode item : data.path("items")) {
            assertEquals(8500L, item.path("skuId").asLong());
            if ("NORMAL".equals(item.path("itemType").asText())) {
                normalCount++;
                assertEquals(10, item.path("qty").asInt());
                assertEquals("10.00", item.path("unitPrice").asText());
                assertEquals("100.00", item.path("lineAmount").asText());
            } else if ("GIFT".equals(item.path("itemType").asText())) {
                giftCount++;
                assertEquals(1, item.path("qty").asInt());
                assertEquals("0.00", item.path("unitPrice").asText());
                assertEquals("0.00", item.path("lineAmount").asText());
                assertEquals("10.00", item.path("giftRefPrice").asText());
                assertEquals(9481L, item.path("giftRuleId").asLong());
            }
        }
        assertEquals(1, normalCount, "应存在 1 行 NORMAL 主品");
        assertEquals(1, giftCount, "应存在 1 行同 SKU 的 GIFT 0 元行");
        // 主品 10 + 同款赠品 1 合并锁库 11
        assertEquals(11, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        assertEquals(39, intField(stockRow(WH_DEFAULT, 8500), "available_qty"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type='ORDER_LOCK' AND biz_no=?",
                Integer.class, data.path("orderNo").asText()));
    }
}
