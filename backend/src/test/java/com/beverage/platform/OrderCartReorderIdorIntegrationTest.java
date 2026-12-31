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
        jdbcTemplate.update("""
                INSERT INTO biz_product_sku (id, spu_id, sku_code, name, box_qty, base_price, moq, status, is_gift_only)
                VALUES (8812, 9901, 'OSKU8812', '赠品专用饮料', 24, 15.00, 1, 'ON_SHELF', 1)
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
        // 赠品专用 SKU（is_gift_only=1）不可作为普通商品加购 → 422 PRODUCT_422_004
        HttpResponse<String> giftOnlyAdd = postJson("/api/v1/store/cart/items", "{\"skuId\":8812,\"qty\":1}", tokenA);
        assertEquals(422, giftOnlyAdd.statusCode(), giftOnlyAdd.body());
        assertEquals("PRODUCT_422_004", parse(giftOnlyAdd.body()).path("code").asText());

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

    @Test
    void cartAddUsesAtomicHincrbyWithQtyCapAndReorderBlocksUnapprovedStore() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER_A, "13900009681", "A店老板", null);
        createOwnedStore(STORE_A, OWNER_A, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8800, "饮料A", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8800, 50, 0, 50, 0);
        String token = loginAndGetToken("13900009681");

        // qty <= 0 与超过单 SKU 上限均 400 COMMON_400_001，且不改变购物车
        HttpResponse<String> zeroQty = postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":0}", token);
        assertEquals(400, zeroQty.statusCode(), zeroQty.body());
        HttpResponse<String> tooMany = postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":10000}", token);
        assertEquals(400, tooMany.statusCode(), tooMany.body());
        assertEquals("COMMON_400_001", parse(tooMany.body()).path("code").asText());
        // 超限直接拒绝且不建键：Redis 中不得因超限请求产生无 TTL 的 cart:{storeId} 残留键
        assertFalse(Boolean.TRUE.equals(stringRedisTemplate.hasKey("cart:" + STORE_A)));
        assertEquals(0, parse(get("/api/v1/store/cart", token).body()).path("data").path("items").size());

        // 并发 20 线程同 SKU 各加 1 箱：Redis HINCRBY 原子累加，最终恰好 20 箱不丢更新
        int threads = 20;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<HttpResponse<String>>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    return postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":1}", token);
                }));
            }
            assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            for (java.util.concurrent.Future<HttpResponse<String>> f : futures) {
                HttpResponse<String> resp = f.get(30, java.util.concurrent.TimeUnit.SECONDS);
                assertEquals(200, resp.statusCode(), resp.body());
            }
        } finally {
            pool.shutdownNow();
        }
        JsonNode cart = parse(get("/api/v1/store/cart", token).body()).path("data");
        assertEquals(1, cart.path("items").size());
        assertEquals(20, cart.path("items").get(0).path("qty").asInt());
        assertEquals("200.00", cart.path("goodsAmount").asText());

        // updateItem 复用加购校验：赠品专用 / 下架 SKU 不允许写入购物车（防止脏项被 getCart 静默丢弃）
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 1 WHERE id = 8800");
        HttpResponse<String> updateGiftOnly = putJson("/api/v1/store/cart/items/8800", "{\"qty\":3}", token);
        assertEquals(422, updateGiftOnly.statusCode(), updateGiftOnly.body());
        assertEquals("PRODUCT_422_004", parse(updateGiftOnly.body()).path("code").asText());
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 0 WHERE id = 8800");
        jdbcTemplate.update("UPDATE biz_product_sku SET status = 'OFF_SHELF' WHERE id = 8800");
        HttpResponse<String> updateOffShelf = putJson("/api/v1/store/cart/items/8800", "{\"qty\":3}", token);
        assertEquals(409, updateOffShelf.statusCode(), updateOffShelf.body());
        assertEquals("PRODUCT_409_001", parse(updateOffShelf.body()).path("code").asText());
        jdbcTemplate.update("UPDATE biz_product_sku SET status = 'ON_SHELF' WHERE id = 8800");
        assertEquals("20", String.valueOf(stringRedisTemplate.opsForHash().get("cart:" + STORE_A, "8800")),
                "updateItem 校验失败不得修改购物车数量");

        // 上限：PUT 可设到 9999；再 +1 触发 400 并原子回滚，保持 9999；PUT 10000 → 400
        HttpResponse<String> setMax = putJson("/api/v1/store/cart/items/8800", "{\"qty\":9999}", token);
        assertEquals(200, setMax.statusCode(), setMax.body());
        HttpResponse<String> exceedCap = postJson("/api/v1/store/cart/items", "{\"skuId\":8800,\"qty\":1}", token);
        assertEquals(400, exceedCap.statusCode(), exceedCap.body());
        assertEquals("COMMON_400_001", parse(exceedCap.body()).path("code").asText());
        JsonNode capped = parse(get("/api/v1/store/cart", token).body()).path("data");
        assertEquals(9999, capped.path("items").get(0).path("qty").asInt());
        assertEquals("9999", String.valueOf(stringRedisTemplate.opsForHash().get("cart:" + STORE_A, "8800")));
        assertTrue(stringRedisTemplate.getExpire("cart:" + STORE_A) > 0, "购物车写入必须刷新 TTL");
        HttpResponse<String> putTooMany = putJson("/api/v1/store/cart/items/8800", "{\"qty\":10000}", token);
        assertEquals(400, putTooMany.statusCode(), putTooMany.body());
        assertEquals(200, httpDelete("/api/v1/store/cart", token).statusCode());

        // 再来一单认证防御：门店 auth_status != APPROVED 时拒绝返回实时批发价（400 STORE_400_001）
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8800, 2), "OWN_DELIVERY", "WECHAT_JSAPI", null, null), token);
        assertEquals(200, created.statusCode(), created.body());
        long orderId = parse(created.body()).path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE biz_store SET auth_status = 'PENDING' WHERE id = ?", STORE_A);
        HttpResponse<String> blocked = postEmpty("/api/v1/store/orders/" + orderId + "/reorder", token);
        assertEquals(400, blocked.statusCode(), blocked.body());
        assertEquals("STORE_400_001", parse(blocked.body()).path("code").asText());
        assertEquals(0, parse(get("/api/v1/store/cart", token).body()).path("data").path("items").size());
        jdbcTemplate.update("UPDATE biz_store SET auth_status = 'APPROVED' WHERE id = ?", STORE_A);

        // 赠品专用 SKU（is_gift_only=1）在再来一单中按不可售跳过
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 1 WHERE id = 8800");
        HttpResponse<String> reorder = postEmpty("/api/v1/store/orders/" + orderId + "/reorder", token);
        assertEquals(200, reorder.statusCode(), reorder.body());
        JsonNode ro = parse(reorder.body()).path("data");
        assertEquals(0, ro.path("items").size());
        assertEquals(1, ro.path("skippedSkuIds").size());
        assertEquals(8800L, ro.path("skippedSkuIds").get(0).asLong());
    }
}
