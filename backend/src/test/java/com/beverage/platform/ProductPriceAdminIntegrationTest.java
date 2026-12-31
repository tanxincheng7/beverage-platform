package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Task 1.6：专属价格后台 CRUD（单店专属价 / 客户等级区域价 / 整箱阶梯价）——
 * 权限 403、价格 > 0 且两位小数 HALF_UP、阶梯区间合法不重叠、唯一键冲突 409、增删改查生效于 4 级价格引擎（含阶梯价）。
 */
class ProductPriceAdminIntegrationTest extends ProductIntegrationTestSupport {

    private static final long ADMIN = 9601;
    private static final long OWNER = 9602;
    private static final long STORE = 9750;
    private static final long SKU = 9830;
    private static final long SKU2 = 9831;
    private static final String ADMIN_PHONE = "13900009601";
    private static final String OWNER_PHONE = "13900009602";

    private HttpResponse<String> httpDelete(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).DELETE();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private void seedBase() {
        createUser(ADMIN, ADMIN_PHONE, "商品管理员", null, "ADMIN");
        createUser(OWNER, OWNER_PHONE, "门店老板", null);
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedSimpleProduct(SKU, "专属价可乐", new BigDecimal("10.00"), 1, null);
        seedSku(SKU2, 9901, "专属价雪碧", new BigDecimal("12.00"), 1, null, "ON_SHELF");
    }

    @Test
    void storePriceCrudValidationPermissionsAndPricingEffect() throws Exception {
        seedBase();
        String adminToken = loginAndGetToken(ADMIN_PHONE);
        String ownerToken = loginAndGetToken(OWNER_PHONE);

        // 非管理员访问三张价格配置列表接口一律 403 AUTH_403_001
        for (String path : List.of("/store-prices", "/tier-region-prices", "/ladder-prices")) {
            HttpResponse<String> denied = get("/api/v1/admin/products" + path, ownerToken);
            assertEquals(403, denied.statusCode(), denied.body());
            assertEquals("AUTH_403_001", parse(denied.body()).path("code").asText());
        }

        String body = "{\"skuId\":9830,\"storeId\":9750,\"price\":12.5,"
                + "\"effectiveStart\":\"2026-01-01 00:00:00\",\"effectiveEnd\":\"2027-01-01 00:00:00\"}";
        HttpResponse<String> created = postJson("/api/v1/admin/products/store-prices", body, adminToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long id = data.path("id").asLong();
        assertEquals("12.50", data.path("price").asText());
        assertEquals(1, data.path("status").asInt());
        assertEquals("2026-01-01 00:00:00", data.path("effectiveStart").asText());
        assertEquals("2027-01-01 00:00:00", data.path("effectiveEnd").asText());

        JsonNode list = parse(get("/api/v1/admin/products/store-prices?skuId=9830&storeId=9750", adminToken).body())
                .path("data");
        assertEquals(1, list.size());
        assertEquals(id, list.get(0).path("id").asLong());

        // 唯一键 (sku_id, store_id) 冲突 → 409 PRODUCT_409_002
        HttpResponse<String> dup = postJson("/api/v1/admin/products/store-prices", body, adminToken);
        assertEquals(409, dup.statusCode(), dup.body());
        assertEquals("PRODUCT_409_002", parse(dup.body()).path("code").asText());

        // 价格边界：=0 / 负数 / 超过两位小数 → 422 PRODUCT_422_005
        for (String badPrice : List.of("0", "-1.5", "12.345")) {
            HttpResponse<String> resp = postJson("/api/v1/admin/products/store-prices",
                    body.replace("\"price\":12.5", "\"price\":" + badPrice), adminToken);
            assertEquals(422, resp.statusCode(), badPrice + " -> " + resp.body());
            assertEquals("PRODUCT_422_005", parse(resp.body()).path("code").asText());
        }
        // 有效期倒挂 → 422
        HttpResponse<String> badWindow = postJson("/api/v1/admin/products/store-prices",
                body.replace("\"effectiveStart\":\"2026-01-01 00:00:00\"",
                        "\"effectiveStart\":\"2028-01-01 00:00:00\""), adminToken);
        assertEquals(422, badWindow.statusCode(), badWindow.body());
        assertEquals("PRODUCT_422_005", parse(badWindow.body()).path("code").asText());
        // status 非 0/1 → 422
        HttpResponse<String> badStatus = postJson("/api/v1/admin/products/store-prices",
                body.replace("}", ",\"status\":2}"), adminToken);
        assertEquals(422, badStatus.statusCode(), badStatus.body());
        // SKU 不存在 → 404 PRODUCT_404_001；门店不存在 → 404 COMMON_404_001
        HttpResponse<String> noSku = postJson("/api/v1/admin/products/store-prices",
                body.replace("\"skuId\":9830", "\"skuId\":999999"), adminToken);
        assertEquals(404, noSku.statusCode(), noSku.body());
        assertEquals("PRODUCT_404_001", parse(noSku.body()).path("code").asText());
        HttpResponse<String> noStore = postJson("/api/v1/admin/products/store-prices",
                body.replace("\"storeId\":9750", "\"storeId\":999999"), adminToken);
        assertEquals(404, noStore.statusCode(), noStore.body());
        assertEquals("COMMON_404_001", parse(noStore.body()).path("code").asText());

        // 更新价格与状态（HALF_UP 归一两位小数）
        HttpResponse<String> upd = putJson("/api/v1/admin/products/store-prices/" + id,
                "{\"skuId\":9830,\"storeId\":9750,\"price\":13.0,\"status\":0}", adminToken);
        assertEquals(200, upd.statusCode(), upd.body());
        assertEquals("13.00", parse(upd.body()).path("data").path("price").asText());
        assertEquals(0, parse(upd.body()).path("data").path("status").asInt());
        // PUT 省略生效区间 → 必须真实清空库中可空列（不能被全局 NOT_NULL 更新策略静默忽略）
        assertTrue(parse(upd.body()).path("data").path("effectiveStart").isNull());
        assertTrue(parse(upd.body()).path("data").path("effectiveEnd").isNull());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_sku_store_price WHERE id = ? AND effective_start IS NULL AND effective_end IS NULL",
                Integer.class, id));

        // 更新为已存在的 (skuId, storeId) 组合 → 409
        HttpResponse<String> second = postJson("/api/v1/admin/products/store-prices",
                "{\"skuId\":9831,\"storeId\":9750,\"price\":11.00}", adminToken);
        assertEquals(200, second.statusCode(), second.body());
        HttpResponse<String> conflict = putJson("/api/v1/admin/products/store-prices/" + id,
                "{\"skuId\":9831,\"storeId\":9750,\"price\":13.00}", adminToken);
        assertEquals(409, conflict.statusCode(), conflict.body());
        assertEquals("PRODUCT_409_002", parse(conflict.body()).path("code").asText());

        HttpResponse<String> missingUpd = putJson("/api/v1/admin/products/store-prices/999999", body, adminToken);
        assertEquals(404, missingUpd.statusCode(), missingUpd.body());
        assertEquals("COMMON_404_001", parse(missingUpd.body()).path("code").asText());

        // 后台配置即时生效于 4 级价格引擎：恢复启用 9.50 → 门店报价命中 STORE_SPECIFIC
        HttpResponse<String> enable = putJson("/api/v1/admin/products/store-prices/" + id,
                "{\"skuId\":9830,\"storeId\":9750,\"price\":9.50,\"status\":1}", adminToken);
        assertEquals(200, enable.statusCode(), enable.body());
        JsonNode quote = parse(postJson("/api/v1/store/products/quote", quoteBody(SKU, 1), ownerToken).body())
                .path("data");
        assertEquals("9.50", quote.path("items").get(0).path("unitPrice").asText());
        assertEquals("STORE_SPECIFIC", quote.path("items").get(0).path("priceType").asText());

        // 删除
        HttpResponse<String> del = httpDelete("/api/v1/admin/products/store-prices/" + id, adminToken);
        assertEquals(200, del.statusCode(), del.body());
        assertTrue(parse(del.body()).path("data").asBoolean());
        HttpResponse<String> delAgain = httpDelete("/api/v1/admin/products/store-prices/" + id, adminToken);
        assertEquals(404, delAgain.statusCode(), delAgain.body());
        assertEquals("COMMON_404_001", parse(delAgain.body()).path("code").asText());
    }

    @Test
    void tierRegionPriceCrudValidationAndPricingEffect() throws Exception {
        seedBase();
        String adminToken = loginAndGetToken(ADMIN_PHONE);
        String ownerToken = loginAndGetToken(OWNER_PHONE);

        HttpResponse<String> created = postJson("/api/v1/admin/products/tier-region-prices",
                "{\"skuId\":9830,\"customerLevel\":\"STANDARD\",\"provinceCode\":\"330000\",\"cityCode\":\"330100\","
                        + "\"price\":11.5,\"priority\":5}", adminToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long id = data.path("id").asLong();
        assertEquals("STANDARD", data.path("customerLevel").asText());
        assertEquals("330000", data.path("provinceCode").asText());
        assertEquals("330100", data.path("cityCode").asText());
        assertEquals("11.50", data.path("price").asText());
        assertEquals(5, data.path("priority").asInt());
        assertEquals(1, data.path("status").asInt());

        // 生效于价格引擎：STANDARD + 330000/330100 命中 TIER_REGION
        JsonNode quote = parse(postJson("/api/v1/store/products/quote", quoteBody(SKU, 2), ownerToken).body())
                .path("data");
        assertEquals("11.50", quote.path("items").get(0).path("unitPrice").asText());
        assertEquals("TIER_REGION", quote.path("items").get(0).path("priceType").asText());

        JsonNode list = parse(get("/api/v1/admin/products/tier-region-prices?skuId=9830", adminToken).body())
                .path("data");
        assertEquals(1, list.size());

        // 校验：非法客户等级 / 价格 0 / 三位小数 / SKU 不存在 → 对应错误码
        HttpResponse<String> badLevel = postJson("/api/v1/admin/products/tier-region-prices",
                "{\"skuId\":9830,\"customerLevel\":\"GOLD\",\"price\":11.00}", adminToken);
        assertEquals(422, badLevel.statusCode(), badLevel.body());
        assertEquals("PRODUCT_422_005", parse(badLevel.body()).path("code").asText());
        HttpResponse<String> zeroPrice = postJson("/api/v1/admin/products/tier-region-prices",
                "{\"skuId\":9830,\"price\":0}", adminToken);
        assertEquals(422, zeroPrice.statusCode(), zeroPrice.body());
        assertEquals("PRODUCT_422_005", parse(zeroPrice.body()).path("code").asText());
        HttpResponse<String> scale3 = postJson("/api/v1/admin/products/tier-region-prices",
                "{\"skuId\":9830,\"price\":11.111}", adminToken);
        assertEquals(422, scale3.statusCode(), scale3.body());
        HttpResponse<String> noSku = postJson("/api/v1/admin/products/tier-region-prices",
                "{\"skuId\":999999,\"price\":11.00}", adminToken);
        assertEquals(404, noSku.statusCode(), noSku.body());
        assertEquals("PRODUCT_404_001", parse(noSku.body()).path("code").asText());

        // 更新：空等级/空省市归一为 ""，停用
        HttpResponse<String> upd = putJson("/api/v1/admin/products/tier-region-prices/" + id,
                "{\"skuId\":9830,\"customerLevel\":\"\",\"provinceCode\":\"\",\"cityCode\":\"\",\"price\":10.8,\"status\":0}",
                adminToken);
        assertEquals(200, upd.statusCode(), upd.body());
        JsonNode updData = parse(upd.body()).path("data");
        assertEquals("", updData.path("customerLevel").asText());
        assertEquals("", updData.path("provinceCode").asText());
        assertEquals("", updData.path("cityCode").asText());
        assertEquals("10.80", updData.path("price").asText());
        assertEquals(0, updData.path("status").asInt());

        HttpResponse<String> missingUpd = putJson("/api/v1/admin/products/tier-region-prices/999999",
                "{\"skuId\":9830,\"price\":10.00}", adminToken);
        assertEquals(404, missingUpd.statusCode(), missingUpd.body());
        assertEquals("COMMON_404_001", parse(missingUpd.body()).path("code").asText());

        HttpResponse<String> del = httpDelete("/api/v1/admin/products/tier-region-prices/" + id, adminToken);
        assertEquals(200, del.statusCode(), del.body());
        assertTrue(parse(del.body()).path("data").asBoolean());
        assertEquals(404, httpDelete("/api/v1/admin/products/tier-region-prices/" + id, adminToken).statusCode());
    }

    @Test
    void ladderPriceCrudValidationOverlapAndPricingEffect() throws Exception {
        seedBase();
        String adminToken = loginAndGetToken(ADMIN_PHONE);
        String ownerToken = loginAndGetToken(OWNER_PHONE);

        HttpResponse<String> created = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9830,\"minQty\":1,\"maxQty\":9,\"price\":9.0}", adminToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long id1 = data.path("id").asLong();
        assertEquals("9.00", data.path("price").asText());
        assertEquals(1, data.path("status").asInt());

        // 生效于价格引擎：qty=3 命中 LADDER 9.00
        JsonNode quote3 = parse(postJson("/api/v1/store/products/quote", quoteBody(SKU, 3), ownerToken).body())
                .path("data");
        assertEquals("9.00", quote3.path("items").get(0).path("unitPrice").asText());
        assertEquals("LADDER", quote3.path("items").get(0).path("priceType").asText());
        assertEquals(id1, quote3.path("items").get(0).path("matchedRuleId").asLong());

        // 唯一键 (sku_id, min_qty) 冲突 → 409
        HttpResponse<String> dupMin = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9830,\"minQty\":1,\"maxQty\":5,\"price\":9.50}", adminToken);
        assertEquals(409, dupMin.statusCode(), dupMin.body());
        assertEquals("PRODUCT_409_002", parse(dupMin.body()).path("code").asText());

        // 区间重叠 [5,12] 与 [1,9] → 422
        HttpResponse<String> overlap = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9830,\"minQty\":5,\"maxQty\":12,\"price\":8.50}", adminToken);
        assertEquals(422, overlap.statusCode(), overlap.body());
        assertEquals("PRODUCT_422_005", parse(overlap.body()).path("code").asText());

        // 区间/价格非法 → 422
        for (String bad : List.of(
                "{\"skuId\":9830,\"minQty\":0,\"maxQty\":3,\"price\":9.00}",
                "{\"skuId\":9830,\"minQty\":10,\"maxQty\":5,\"price\":9.00}",
                "{\"skuId\":9830,\"minQty\":10,\"maxQty\":20,\"price\":0}",
                "{\"skuId\":9830,\"minQty\":10,\"maxQty\":20,\"price\":8.888}")) {
            HttpResponse<String> resp = postJson("/api/v1/admin/products/ladder-prices", bad, adminToken);
            assertEquals(422, resp.statusCode(), bad + " -> " + resp.body());
            assertEquals("PRODUCT_422_005", parse(resp.body()).path("code").asText());
        }
        HttpResponse<String> noSku = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":999999,\"minQty\":1,\"maxQty\":5,\"price\":9.00}", adminToken);
        assertEquals(404, noSku.statusCode(), noSku.body());
        assertEquals("PRODUCT_404_001", parse(noSku.body()).path("code").asText());

        // 创建无上限阶梯 [10, null] → 与任何 minQty>=10 的新区间重叠
        HttpResponse<String> openEnded = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9830,\"minQty\":10,\"price\":8.0}", adminToken);
        assertEquals(200, openEnded.statusCode(), openEnded.body());
        assertEquals("8.00", parse(openEnded.body()).path("data").path("price").asText());
        HttpResponse<String> overlapOpen = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9830,\"minQty\":20,\"maxQty\":30,\"price\":7.50}", adminToken);
        assertEquals(422, overlapOpen.statusCode(), overlapOpen.body());
        assertEquals("PRODUCT_422_005", parse(overlapOpen.body()).path("code").asText());

        // 更新：合法收窄 [1,5]；非法 max<min → 422；改为已存在的 minQty=10 → 409
        HttpResponse<String> upd = putJson("/api/v1/admin/products/ladder-prices/" + id1,
                "{\"skuId\":9830,\"minQty\":1,\"maxQty\":5,\"price\":9.20}", adminToken);
        assertEquals(200, upd.statusCode(), upd.body());
        assertEquals("9.20", parse(upd.body()).path("data").path("price").asText());
        HttpResponse<String> badUpd = putJson("/api/v1/admin/products/ladder-prices/" + id1,
                "{\"skuId\":9830,\"minQty\":1,\"maxQty\":0,\"price\":9.20}", adminToken);
        assertEquals(422, badUpd.statusCode(), badUpd.body());
        assertEquals("PRODUCT_422_005", parse(badUpd.body()).path("code").asText());
        HttpResponse<String> dupUpd = putJson("/api/v1/admin/products/ladder-prices/" + id1,
                "{\"skuId\":9830,\"minQty\":10,\"maxQty\":20,\"price\":9.20}", adminToken);
        assertEquals(409, dupUpd.statusCode(), dupUpd.body());
        assertEquals("PRODUCT_409_002", parse(dupUpd.body()).path("code").asText());

        HttpResponse<String> missingUpd = putJson("/api/v1/admin/products/ladder-prices/999999",
                "{\"skuId\":9830,\"minQty\":1,\"maxQty\":2,\"price\":9.00}", adminToken);
        assertEquals(404, missingUpd.statusCode(), missingUpd.body());
        assertEquals("COMMON_404_001", parse(missingUpd.body()).path("code").asText());

        // 删除后列表与报价回落 BASE
        HttpResponse<String> del1 = httpDelete("/api/v1/admin/products/ladder-prices/" + id1, adminToken);
        assertEquals(200, del1.statusCode(), del1.body());
        assertTrue(parse(del1.body()).path("data").asBoolean());
        JsonNode list = parse(get("/api/v1/admin/products/ladder-prices?skuId=9830", adminToken).body())
                .path("data");
        assertEquals(1, list.size());
        JsonNode quote1 = parse(postJson("/api/v1/store/products/quote", quoteBody(SKU, 1), ownerToken).body())
                .path("data");
        assertEquals("10.00", quote1.path("items").get(0).path("unitPrice").asText());
        assertEquals("BASE", quote1.path("items").get(0).path("priceType").asText());
        assertEquals(404, httpDelete("/api/v1/admin/products/ladder-prices/" + id1, adminToken).statusCode());

        // PUT 省略 maxQty → 真实清空为无上限（显式 set 可空列），且即时生效于价格引擎（qty=50 仍命中 LADDER）
        HttpResponse<String> sku2Created = postJson("/api/v1/admin/products/ladder-prices",
                "{\"skuId\":9831,\"minQty\":1,\"maxQty\":9,\"price\":11.0}", adminToken);
        assertEquals(200, sku2Created.statusCode(), sku2Created.body());
        long idSku2 = parse(sku2Created.body()).path("data").path("id").asLong();
        HttpResponse<String> clearMax = putJson("/api/v1/admin/products/ladder-prices/" + idSku2,
                "{\"skuId\":9831,\"minQty\":1,\"price\":11.5}", adminToken);
        assertEquals(200, clearMax.statusCode(), clearMax.body());
        assertTrue(parse(clearMax.body()).path("data").path("maxQty").isNull());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_sku_ladder_price WHERE id = ? AND max_qty IS NULL", Integer.class, idSku2));
        JsonNode quote50 = parse(postJson("/api/v1/store/products/quote", quoteBody(SKU2, 50), ownerToken).body())
                .path("data");
        assertEquals("11.50", quote50.path("items").get(0).path("unitPrice").asText());
        assertEquals("LADDER", quote50.path("items").get(0).path("priceType").asText());
    }
}
