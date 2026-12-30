package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 7：购物车增改删/清空/隔离、跨门店 IDOR（查看/取消/再来一单均 403）、
 * 一键再来一单按最新价格重算（绝不照抄旧快照价）并回填购物车、下架 SKU 跳过。
 */
class OrderCartReorderIdorIntegrationTest extends OrderIntegrationTestSupport {

    private static final long OWNER_A = 9681;
    private static final long OWNER_B = 9682;
    private static final long STORE_A = 9301;
    private static final long STORE_B = 9302;

    @Test
    void cartCrudIsolationAndReorderWithLatestPriceAndIdor() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER_A, "13900009681", "A店老板", null);
        createUser(OWNER_B, "13900009682", "B店老板", null);
        createOwnedStore(STORE_A, OWNER_A, "APPROVED", "330000", "330100", "STANDARD", 1);
        createOwnedStore(STORE_B, OWNER_B, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8800, "饮料A", bd("10.00"), 1);
        seedOrderProduct(8801, "饮料B", bd("20.00"), 1);
        seedOrderProduct(8803, "区域禁售饮料", bd("30.00"), 1);
        seedOrderProduct(8804, "下架饮料", bd("40.00"), 1);
        seedStoreAreaRule(9490, 8803, "DENY", "330000", "330100");
        jdbcTemplate.update("UPDATE biz_product_sku SET status = 'OFF_SHELF' WHERE id = 8804");
        jdbcTemplate.update("""
                INSERT INTO biz_product_sku (id, spu_id, sku_code, name, box_qty, base_price, moq, status)
                VALUES (8810, 9901, 'OSKU8810', '饮料C', 24, 30.00, 1, 'ON_SHELF')
                """);
        seedStock(WH_DEFAULT, 8800, 50, 0, 50, 0);
        seedStock(WH_DEFAULT, 8801, 50, 0, 50, 0);
        seedStock(WH_DEFAULT, 8810, 50, 0, 50, 0);
        String tokenA = loginAndGetToken("13900009681");
        String tokenB = loginAndGetToken("13900009682");

        // 购物车增/改/删/校验
        HttpResponse<String> add = postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":2}", tokenA);
        assertEquals(200, add.statusCode(), add.body());
        JsonNode cart1 = parse(add.body()).path("data");
        assertEquals(1, cart1.path("items").size());
        assertEquals(2, cart1.path("items").get(0).path("qty").asInt());
        assertEquals("10.00", cart1.path("items").get(0).path("unitPrice").asText());
        assertEquals("20.00", cart1.path("items").get(0).path("lineAmount").asText());
        assertEquals("20.00", cart1.path("goodsAmount").asText());
        assertTrue(cart1.path("wholesalePriceVisible").asBoolean());

        JsonNode cart2 = parse(postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":1}", tokenA).body()).path("data");
        assertEquals(3, cart2.path("items").get(0).path("qty").asInt());
        assertEquals("30.00", cart2.path("goodsAmount").asText());

        JsonNode cart3 = parse(putJson("/api/v1/store/cart/items/8800", "{\"qty\":5}", tokenA).body()).path("data");
        assertEquals(5, cart3.path("items").get(0).path("qty").asInt());
        assertEquals("50.00", cart3.path("goodsAmount").asText());

        HttpResponse<String> updateMissing = putJson("/api/v1/store/cart/items/9999", "{\"qty\":1}", tokenA);
        assertEquals(404, updateMissing.statusCode(), updateMissing.body());
        assertEquals("ORDER_404_002", parse(updateMissing.body()).path("code").asText());

        HttpResponse<String> areaDenied = postJson("/api/v1/store/cart/items", "{\"skuId\":8803,\"qty\":1}", tokenA);
        assertEquals(422, areaDenied.statusCode(), areaDenied.body());
        assertEquals("PRODUCT_422_001", parse(areaDenied.body()).path("code").asText());
        HttpResponse<String> offShelf = postJson("/api/v1/store/cart/items", "{\"skuId\":8804,\"qty\":1}", tokenA);
        assertEquals(409, offShelf.statusCode(), offShelf.body());
        assertEquals("PRODUCT_409_001", parse(offShelf.body()).path("code").asText());

        // 门店隔离：B 店加购 8801 不影响 A 店；篡改 storeId 查询参数被忽略
        assertEquals(0, parse(get("/api/v1/store/cart?storeId=9301", tokenB).body()).path("data").path("items").size());
        assertEquals(200, postJson("/api/v1/store/cart/items", "{\"skuId\":8801,\"qty\":1}", tokenB).statusCode());
        JsonNode cartB = parse(get("/api/v1/store/cart?storeId=9301", tokenB).body()).path("data");
        assertEquals(1, cartB.path("items").size());
        assertEquals(8801L, cartB.path("items").get(0).path("skuId").asLong());
        JsonNode cartA = parse(get("/api/v1/store/cart?storeId=9302", tokenA).body()).path("data");
        assertEquals(1, cartA.path("items").size());
        assertEquals(8800L, cartA.path("items").get(0).path("skuId").asLong());

        // A 店下单（8800 x2 + 8801 x1 = 40.00）
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8800, 2, 8801, 1), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, "40.00"), tokenA);
        assertEquals(200, created.statusCode(), created.body());
        long orderId = parse(created.body()).path("data").path("id").asLong();
        assertEquals("40.00", parse(created.body()).path("data").path("totalAmount").asText());

        // 跨门店 IDOR：B 店查看/取消/再来一单/确认收货 A 店订单全部 403 ORDER_403_001
        HttpResponse<String> viewOther = get("/api/v1/store/orders/" + orderId, tokenB);
        assertEquals(403, viewOther.statusCode(), viewOther.body());
        assertEquals("ORDER_403_001", parse(viewOther.body()).path("code").asText());
        HttpResponse<String> cancelOther = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", tokenB);
        assertEquals(403, cancelOther.statusCode(), cancelOther.body());
        assertEquals("ORDER_403_001", parse(cancelOther.body()).path("code").asText());
        HttpResponse<String> reorderOther = postEmpty("/api/v1/store/orders/" + orderId + "/reorder", tokenB);
        assertEquals(403, reorderOther.statusCode(), reorderOther.body());
        assertEquals("ORDER_403_001", parse(reorderOther.body()).path("code").asText());
        HttpResponse<String> receiveOther = postEmpty("/api/v1/store/orders/" + orderId + "/confirm-receive", tokenB);
        assertEquals(403, receiveOther.statusCode(), receiveOther.body());
        assertEquals("ORDER_403_001", parse(receiveOther.body()).path("code").asText());
        assertFalse(get("/api/v1/store/orders", tokenB).body().contains("\"id\":" + orderId));
        assertTrue(get("/api/v1/store/orders", tokenA).body().contains("\"id\":" + orderId));

        // 价格变动 + SKU 下架后再来一单：按最新价格重算、不照抄旧价；下架 SKU 跳过；回填购物车
        jdbcTemplate.update("UPDATE biz_product_sku SET base_price = 12.50 WHERE id = 8800");
        jdbcTemplate.update("UPDATE biz_product_sku SET status = 'OFF_SHELF' WHERE id = 8801");
        assertEquals(200, httpDelete("/api/v1/store/cart", tokenA).statusCode());
        HttpResponse<String> reorder = postEmpty("/api/v1/store/orders/" + orderId + "/reorder", tokenA);
        assertEquals(200, reorder.statusCode(), reorder.body());
        JsonNode ro = parse(reorder.body()).path("data");
        assertEquals(1, ro.path("items").size());
        assertEquals(8800L, ro.path("items").get(0).path("skuId").asLong());
        assertEquals("12.50", ro.path("items").get(0).path("unitPrice").asText());
        assertEquals("25.00", ro.path("items").get(0).path("lineAmount").asText());
        assertEquals("25.00", ro.path("goodsAmount").asText());
        assertEquals(1, ro.path("skippedSkuIds").size());
        assertEquals(8801L, ro.path("skippedSkuIds").get(0).asLong());
        assertEquals(8800L, ro.path("cartSkuIds").get(0).asLong());

        // 回填后的购物车按最新价格展示；原订单仍保留历史旧价快照（10.00）证明未照抄
        JsonNode refilled = parse(get("/api/v1/store/cart", tokenA).body()).path("data");
        assertEquals(1, refilled.path("items").size());
        assertEquals(8800L, refilled.path("items").get(0).path("skuId").asLong());
        assertEquals(2, refilled.path("items").get(0).path("qty").asInt());
        assertEquals("12.50", refilled.path("items").get(0).path("unitPrice").asText());
        JsonNode oldDetail = parse(get("/api/v1/store/orders/" + orderId, tokenA).body()).path("data");
        JsonNode old8800 = null;
        for (JsonNode n : oldDetail.path("items")) {
            if (n.path("skuId").asLong() == 8800L) {
                old8800 = n;
            }
        }
        assertEquals("10.00", old8800.path("unitPrice").asText());

        // 清空购物车
        assertEquals(200, httpDelete("/api/v1/store/cart", tokenA).statusCode());
        assertEquals(0, parse(get("/api/v1/store/cart", tokenA).body()).path("data").path("items").size());
    }
}
