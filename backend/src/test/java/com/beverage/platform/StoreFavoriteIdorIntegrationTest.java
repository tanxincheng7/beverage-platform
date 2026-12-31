package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 7：常购清单基于服务端 currentStoreId、防 IDOR（A 店不可查询/删除 B 店常购项）、重复收藏幂等、区域过滤与脱敏。
 */
class StoreFavoriteIdorIntegrationTest extends ProductIntegrationTestSupport {

    private static final long STORE_A = 9760;
    private static final long STORE_B = 9761;

    @Test
    void favoritesAreIsolatedPerStoreWithIdempotentAddAndAreaFiltering() throws Exception {
        createUser(9660, "13900009660", "双店老板", null);
        createOwnedStore(STORE_A, 9660, "APPROVED", "330000", "330100", "STANDARD", 1);
        createOwnedStore(STORE_B, 9660, "APPROVED", "330000", "330100", "STANDARD", 0);

        seedCategory(9900, "测试分类");
        seedSpu(9901, 9900, "测试SPU", "ON_SHELF");
        seedSku(9840, 9901, "饮料A", new BigDecimal("12.00"), 1, null, "ON_SHELF");
        seedSku(9841, 9901, "饮料B", new BigDecimal("15.00"), 1, null, "ON_SHELF");
        seedSku(9842, 9901, "区域禁售饮料", new BigDecimal("20.00"), 1, null, "ON_SHELF");
        seedSku(9843, 9901, "下架饮料", new BigDecimal("22.00"), 1, null, "OFF_SHELF");
        seedSku(9844, 9901, "赠品专用饮料", new BigDecimal("30.00"), 1, null, "ON_SHELF");
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 1 WHERE id = 9844");
        seedAreaRule(9960, "SKU", 9842, "DENY", "330000", "330100");

        String token = loginAndGetToken("13900009660");
        switchStore(token, STORE_A);

        // A 店收藏 9840 两次 → 幂等返回同一 favoriteId，DB 仅 1 行
        HttpResponse<String> add1 = postJson("/api/v1/store/favorites", "{\"skuId\":9840}", token);
        assertEquals(200, add1.statusCode(), add1.body());
        long favA1 = parse(add1.body()).path("data").path("favoriteId").asLong();
        HttpResponse<String> add2 = postJson("/api/v1/store/favorites", "{\"skuId\":9840}", token);
        assertEquals(200, add2.statusCode(), add2.body());
        assertEquals(favA1, parse(add2.body()).path("data").path("favoriteId").asLong());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_store_favorite WHERE store_id = ? AND sku_id = ?", Integer.class, STORE_A, 9840));

        long favA2 = parse(postJson("/api/v1/store/favorites", "{\"skuId\":9841}", token).body())
                .path("data").path("favoriteId").asLong();

        // 区域禁售 SKU 不可收藏（422），下架 SKU 不可收藏（409）
        HttpResponse<String> areaDenied = postJson("/api/v1/store/favorites", "{\"skuId\":9842}", token);
        assertEquals(422, areaDenied.statusCode(), areaDenied.body());
        assertEquals("PRODUCT_422_001", parse(areaDenied.body()).path("code").asText());
        HttpResponse<String> offShelf = postJson("/api/v1/store/favorites", "{\"skuId\":9843}", token);
        assertEquals(409, offShelf.statusCode(), offShelf.body());
        assertEquals("PRODUCT_409_001", parse(offShelf.body()).path("code").asText());
        // 赠品专用 SKU（is_gift_only=1）不可收藏 → 422 PRODUCT_422_004
        HttpResponse<String> giftOnly = postJson("/api/v1/store/favorites", "{\"skuId\":9844}", token);
        assertEquals(422, giftOnly.statusCode(), giftOnly.body());
        assertEquals("PRODUCT_422_004", parse(giftOnly.body()).path("code").asText());

        // 直接写入区域禁售与赠品专用的历史收藏（脏数据）→ 列表必须过滤
        jdbcTemplate.update("INSERT INTO biz_store_favorite (id, store_id, sku_id, freq_count) VALUES (9960, ?, 9842, 0)", STORE_A);
        jdbcTemplate.update("INSERT INTO biz_store_favorite (id, store_id, sku_id, freq_count) VALUES (9961, ?, 9844, 0)", STORE_A);

        // 切到 B 店：看不到 A 店常购；B 店收藏 9841
        switchStore(token, STORE_B);
        assertEquals(0, parse(get("/api/v1/store/favorites", token).body()).path("data").size());
        long favB1 = parse(postJson("/api/v1/store/favorites", "{\"skuId\":9841}", token).body())
                .path("data").path("favoriteId").asLong();

        // 切回 A 店：即便查询参数篡改 storeId=9761 也只返回 A 店数据；区域禁售项不出现
        switchStore(token, STORE_A);
        HttpResponse<String> aListResp = get("/api/v1/store/favorites?storeId=" + STORE_B, token);
        assertEquals(200, aListResp.statusCode(), aListResp.body());
        JsonNode aList = parse(aListResp.body()).path("data");
        assertEquals(2, aList.size());
        List<Long> favIds = aList.valueStream().map(n -> n.path("favoriteId").asLong()).toList();
        assertTrue(favIds.contains(favA1) && favIds.contains(favA2));
        assertFalse(favIds.contains(favB1), "A 店不得看到 B 店常购项");
        assertFalse(aListResp.body().contains("区域禁售饮料"), "区域不可售 SKU 应被列表过滤");
        assertFalse(aListResp.body().contains("赠品专用饮料"), "赠品专用 SKU 应被常购列表过滤");
        JsonNode fav9840 = aList.valueStream().filter(n -> n.path("skuId").asLong() == 9840).findFirst().orElseThrow();
        assertEquals("12.00", fav9840.path("basePrice").asText());

        // IDOR：A 店删除 B 店常购项 → 403 PRODUCT_403_001，B 店数据保持不变
        HttpResponse<String> crossDelete = delete("/api/v1/store/favorites/" + favB1, token);
        assertEquals(403, crossDelete.statusCode(), crossDelete.body());
        assertEquals("PRODUCT_403_001", parse(crossDelete.body()).path("code").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_store_favorite WHERE id = ?", Integer.class, favB1));

        // 删除自己的常购项成功，重复删除 404 PRODUCT_404_004
        HttpResponse<String> delOwn = delete("/api/v1/store/favorites/" + favA1, token);
        assertEquals(200, delOwn.statusCode(), delOwn.body());
        assertTrue(parse(delOwn.body()).path("data").path("deleted").asBoolean());
        HttpResponse<String> delAgain = delete("/api/v1/store/favorites/" + favA1, token);
        assertEquals(404, delAgain.statusCode(), delAgain.body());
        assertEquals("PRODUCT_404_004", parse(delAgain.body()).path("code").asText());
    }

    private HttpResponse<String> delete(String path, String token) throws Exception {
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url(path)))
                .DELETE();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), java.net.http.HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
