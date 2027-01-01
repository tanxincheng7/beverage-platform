package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6：买赠/满赠规则 CRUD + 计算引擎（stackable 叠加/不叠加、满额边界、时间窗/状态、giftRefPrice 快照、赠品不可单买）。
 */
class ProductPromoGiftIntegrationTest extends ProductIntegrationTestSupport {

    private static final long STORE = 9750;
    private static final long MAIN_A = 9830;
    private static final long MAIN_B = 9831;
    private static final long GIFT = 9835;

    private void seedData() {
        createUser(9650, "13900009650", "促销老板", null);
        createUser(9651, "13900009651", "促销管理员", null, "ADMIN");
        createOwnedStore(STORE, 9650, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedSimpleProduct(MAIN_A, "主品A", new BigDecimal("10.00"), 1, null);
        seedSku(MAIN_B, 9901, "主品B", new BigDecimal("20.00"), 1, null, "ON_SHELF");
        seedSku(GIFT, 9901, "赠品饮料", new BigDecimal("24.00"), 1, null, "ON_SHELF");
    }

    private long createRule(String adminToken, String json) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/admin/products/promo-rules", json, adminToken);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data").path("id").asLong();
    }

    private JsonNode quoteData(String token, String itemsJson) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/store/products/quote", itemsJson, token);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data");
    }

    @Test
    void buyXGiftYStackableCapAndNonStackableWithAdminCrud() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        String ruleJson = "{\"name\":\"买5送1\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,\"giftSkuId\":9835,"
                + "\"thresholdQty\":5,\"giftQty\":1,\"stackable\":true,\"maxGiftQty\":10,\"priority\":10}";
        long ruleId = createRule(adminToken, ruleJson);

        // 列表可查
        assertTrue(get("/api/v1/admin/products/promo-rules", adminToken).body().contains("买5送1"));

        // 买 12 箱（stackable=true）→ floor(12/5)=2 份
        JsonNode data = quoteData(ownerToken, quoteBody(MAIN_A, 12));
        assertEquals(1, data.path("gifts").size());
        JsonNode gift = data.path("gifts").get(0);
        assertEquals(ruleId, gift.path("promoRuleId").asLong());
        assertEquals("BUY_X_GIFT_Y", gift.path("ruleType").asText());
        assertEquals("5", gift.path("triggerThreshold").asText());
        assertEquals(GIFT, gift.path("giftSkuId").asLong());
        assertEquals("赠品饮料", gift.path("giftSkuName").asText());
        assertEquals(2, gift.path("giftQty").asInt());
        assertEquals("24.00", gift.path("giftRefPrice").asText());

        // 买 60 箱 → floor(60/5)=12，但 maxGiftQty=10 封顶 → 10
        JsonNode capped = quoteData(ownerToken, quoteBody(MAIN_A, 60));
        assertEquals(10, capped.path("gifts").get(0).path("giftQty").asInt());

        // PUT 改为不叠加（stackable=false）→ 仍送 1 份
        HttpResponse<String> updated = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                ruleJson.replace("\"stackable\":true", "\"stackable\":false"), adminToken);
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals(false, parse(updated.body()).path("data").path("stackable").asBoolean());
        JsonNode nonStack = quoteData(ownerToken, quoteBody(MAIN_A, 12));
        assertEquals(1, nonStack.path("gifts").get(0).path("giftQty").asInt());

        // 批量删除后规则不生效
        HttpResponse<String> deleted = postJson("/api/v1/admin/products/promo-rules/batch-delete",
                "{\"ids\":[" + ruleId + "]}", adminToken);
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertEquals(1, parse(deleted.body()).path("data").path("deleted").asInt());
        assertEquals(0, quoteData(ownerToken, quoteBody(MAIN_A, 12)).path("gifts").size());
    }

    @Test
    void fullAmountGiftBoundaryExactAndMissingByOneCent() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        String ruleJson = "{\"name\":\"满100送1\",\"ruleType\":\"FULL_AMOUNT_GIFT\",\"giftSkuId\":9835,"
                + "\"thresholdAmount\":100.00,\"giftQty\":1,\"stackable\":true}";
        long ruleId = createRule(adminToken, ruleJson);

        // 恰好达标：10 × 10.00 = 100.00 → 1 份
        JsonNode exact = quoteData(ownerToken, quoteBody(MAIN_A, 10));
        assertEquals(1, exact.path("gifts").size());
        JsonNode gift = exact.path("gifts").get(0);
        assertEquals("FULL_AMOUNT_GIFT", gift.path("ruleType").asText());
        assertEquals("100.00", gift.path("triggerThreshold").asText());
        assertEquals(1, gift.path("giftQty").asInt());
        assertEquals("24.00", gift.path("giftRefPrice").asText());

        // 多主品实付净额合计：8×10 + 1×20 = 100.00 → 1 份
        JsonNode combined = quoteData(ownerToken,
                "{\"items\":[{\"skuId\":9830,\"qty\":8},{\"skuId\":9831,\"qty\":1}]}");
        assertEquals(1, combined.path("gifts").size());

        // 门槛提高 0.01：100.01 > 100.00 → 差 0.01 不达标
        HttpResponse<String> raised = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                ruleJson.replace("\"thresholdAmount\":100.00", "\"thresholdAmount\":100.01"), adminToken);
        assertEquals(200, raised.statusCode(), raised.body());
        assertEquals(0, quoteData(ownerToken, quoteBody(MAIN_A, 10)).path("gifts").size());

        // 叠加：门槛 50.00，100.00 → floor(100/50)=2 份
        HttpResponse<String> half = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                ruleJson.replace("\"thresholdAmount\":100.00", "\"thresholdAmount\":50.00"), adminToken);
        assertEquals(200, half.statusCode(), half.body());
        assertEquals(2, quoteData(ownerToken, quoteBody(MAIN_A, 10)).path("gifts").get(0).path("giftQty").asInt());
    }

    @Test
    void ruleWindowAndStatusGate() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        String base = "{\"name\":\"限时买5送1\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,\"giftSkuId\":9835,"
                + "\"thresholdQty\":5,\"giftQty\":1";
        // 未到生效期
        long ruleId = createRule(adminToken, base + ",\"startTime\":\"2099-01-01 00:00:00\",\"endTime\":\"2099-12-31 23:59:59\"}");
        assertEquals(0, quoteData(ownerToken, quoteBody(MAIN_A, 5)).path("gifts").size());
        // 已过期
        HttpResponse<String> expired = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                base + ",\"startTime\":\"2020-01-01 00:00:00\",\"endTime\":\"2020-12-31 23:59:59\"}", adminToken);
        assertEquals(200, expired.statusCode(), expired.body());
        assertEquals(0, quoteData(ownerToken, quoteBody(MAIN_A, 5)).path("gifts").size());
        // 时间窗内但 DISABLED
        HttpResponse<String> disabled = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                base + ",\"startTime\":\"2020-01-01 00:00:00\",\"endTime\":\"2099-12-31 23:59:59\",\"status\":\"DISABLED\"}",
                adminToken);
        assertEquals(200, disabled.statusCode(), disabled.body());
        assertEquals(0, quoteData(ownerToken, quoteBody(MAIN_A, 5)).path("gifts").size());
        // 时间窗内且 ENABLED → 生效
        HttpResponse<String> enabled = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                base + ",\"startTime\":\"2020-01-01 00:00:00\",\"endTime\":\"2099-12-31 23:59:59\",\"status\":\"ENABLED\"}",
                adminToken);
        assertEquals(200, enabled.statusCode(), enabled.body());
        assertEquals(1, quoteData(ownerToken, quoteBody(MAIN_A, 5)).path("gifts").size());
    }

    @Test
    void giftSkuCannotBePurchasedAlone() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        // Task 1.6：仅 is_gift_only=1 的赠品专用 SKU 禁止单独购买；正常商品兼作赠品不再误伤
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 1 WHERE id = ?", GIFT);
        createRule(adminToken, "{\"name\":\"买5送1\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,\"giftSkuId\":9835,"
                + "\"thresholdQty\":5,\"giftQty\":1,\"stackable\":true}");

        // 仅赠品专用 SKU 单独报价 → 422 PRODUCT_422_004
        HttpResponse<String> onlyGift = postJson("/api/v1/store/products/quote", quoteBody(GIFT, 1), ownerToken);
        assertEquals(422, onlyGift.statusCode(), onlyGift.body());
        assertEquals("PRODUCT_422_004", parse(onlyGift.body()).path("code").asText());

        // 主品 + 赠品混入 → 同样拦截
        HttpResponse<String> mixed = postJson("/api/v1/store/products/quote",
                "{\"items\":[{\"skuId\":9830,\"qty\":5},{\"skuId\":9835,\"qty\":1}]}", ownerToken);
        assertEquals(422, mixed.statusCode(), mixed.body());
        assertEquals("PRODUCT_422_004", parse(mixed.body()).path("code").asText());
    }

    @Test
    void normalSkuWithIsGiftOnlyZeroCanBeBrowsedQuotedAndGiftedToItself() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        // 买 10 箱正常可乐（is_gift_only=0）送 1 箱同款正常可乐：mainSkuId 空=适用全部主品
        createRule(adminToken, "{\"name\":\"买10送同款\",\"ruleType\":\"BUY_X_GIFT_Y\",\"giftSkuId\":9830,"
                + "\"thresholdQty\":10,\"giftQty\":1,\"stackable\":false}");

        // ① 正常商品（is_gift_only=0）可正常浏览列表与详情
        JsonNode listData = parse(get("/api/v1/store/products?keyword=主品A", ownerToken).body()).path("data");
        boolean found = false;
        for (JsonNode n : listData) {
            if (n.path("skuId").asLong() == MAIN_A) {
                found = true;
                assertEquals("10.00", n.path("basePrice").asText());
            }
        }
        assertTrue(found, "正常商品兼作赠品后仍应出现在门店商品列表");
        HttpResponse<String> detail = get("/api/v1/store/products/" + MAIN_A, ownerToken);
        assertEquals(200, detail.statusCode(), detail.body());
        assertEquals("10.00", parse(detail.body()).path("data").path("basePrice").asText());

        // ② 可正常报价：买 10 箱送 1 箱同款（giftSkuId == 正常 SKU）
        JsonNode ten = quoteData(ownerToken, quoteBody(MAIN_A, 10));
        assertEquals("100.00", ten.path("goodsAmount").asText());
        assertEquals(1, ten.path("gifts").size());
        assertEquals(MAIN_A, ten.path("gifts").get(0).path("giftSkuId").asLong());
        assertEquals("主品A", ten.path("gifts").get(0).path("giftSkuName").asText());
        assertEquals(1, ten.path("gifts").get(0).path("giftQty").asInt());
        assertEquals("10.00", ten.path("gifts").get(0).path("giftRefPrice").asText());
        // 买 1 箱同样可报价（不再因出现在买赠规则 gift_sku_id 被一刀切拦截）
        JsonNode one = quoteData(ownerToken, quoteBody(MAIN_A, 1));
        assertEquals("10.00", one.path("goodsAmount").asText());
        assertEquals(0, one.path("gifts").size());

        // ③ 赠品专用 SKU（is_gift_only=1）仍被拦截：列表过滤/详情/报价 422 PRODUCT_422_004
        jdbcTemplate.update("UPDATE biz_product_sku SET is_gift_only = 1 WHERE id = ?", GIFT);
        assertFalse(get("/api/v1/store/products?keyword=赠品饮料", ownerToken).body()
                .contains("\"skuId\":" + GIFT));
        HttpResponse<String> detailGift = get("/api/v1/store/products/" + GIFT, ownerToken);
        assertEquals(422, detailGift.statusCode(), detailGift.body());
        assertEquals("PRODUCT_422_004", parse(detailGift.body()).path("code").asText());
        HttpResponse<String> quoteGift = postJson("/api/v1/store/products/quote", quoteBody(GIFT, 1), ownerToken);
        assertEquals(422, quoteGift.statusCode(), quoteGift.body());
        assertEquals("PRODUCT_422_004", parse(quoteGift.body()).path("code").asText());
    }

    @Test
    void promoRuleCrudValidation() throws Exception {
        seedData();
        String adminToken = loginAndGetToken("13900009651");

        // BUY_X_GIFT_Y 缺 thresholdQty → 422 PRODUCT_422_005
        HttpResponse<String> bad1 = postJson("/api/v1/admin/products/promo-rules",
                "{\"name\":\"非法1\",\"ruleType\":\"BUY_X_GIFT_Y\",\"giftSkuId\":9835,\"giftQty\":1}", adminToken);
        assertEquals(422, bad1.statusCode(), bad1.body());
        assertEquals("PRODUCT_422_005", parse(bad1.body()).path("code").asText());

        // FULL_AMOUNT_GIFT 负金额 → 422
        HttpResponse<String> bad2 = postJson("/api/v1/admin/products/promo-rules",
                "{\"name\":\"非法2\",\"ruleType\":\"FULL_AMOUNT_GIFT\",\"giftSkuId\":9835,\"thresholdAmount\":-1,\"giftQty\":1}",
                adminToken);
        assertEquals(422, bad2.statusCode(), bad2.body());

        // startTime 晚于 endTime → 422
        HttpResponse<String> bad3 = postJson("/api/v1/admin/products/promo-rules",
                "{\"name\":\"非法3\",\"ruleType\":\"BUY_X_GIFT_Y\",\"giftSkuId\":9835,\"thresholdQty\":5,\"giftQty\":1,"
                        + "\"startTime\":\"2027-01-01 00:00:00\",\"endTime\":\"2026-01-01 00:00:00\"}", adminToken);
        assertEquals(422, bad3.statusCode(), bad3.body());

        // mainSkuId == giftSkuId → 422
        HttpResponse<String> bad4 = postJson("/api/v1/admin/products/promo-rules",
                "{\"name\":\"非法4\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9835,\"giftSkuId\":9835,\"thresholdQty\":5,\"giftQty\":1}",
                adminToken);
        assertEquals(422, bad4.statusCode(), bad4.body());

        // 更新不存在规则 → 404 PRODUCT_404_003
        HttpResponse<String> notFound = putJson("/api/v1/admin/products/promo-rules/123456",
                "{\"name\":\"不存在\",\"ruleType\":\"BUY_X_GIFT_Y\",\"giftSkuId\":9835,\"thresholdQty\":5,\"giftQty\":1}",
                adminToken);
        assertEquals(404, notFound.statusCode(), notFound.body());
        assertEquals("PRODUCT_404_003", parse(notFound.body()).path("code").asText());

        // 正常创建（stackable 缺省 true）
        String valid = "{\"name\":\"合法规则\",\"ruleType\":\"BUY_X_GIFT_Y\",\"giftSkuId\":9835,\"thresholdQty\":5,\"giftQty\":2}";
        HttpResponse<String> created = postJson("/api/v1/admin/products/promo-rules", valid, adminToken);
        assertEquals(200, created.statusCode(), created.body());
        long ruleId = parse(created.body()).path("data").path("id").asLong();
        assertEquals(true, parse(created.body()).path("data").path("stackable").asBoolean());
        assertEquals("ENABLED", parse(created.body()).path("data").path("status").asText());

        // 更新 name
        HttpResponse<String> updated = putJson("/api/v1/admin/products/promo-rules/" + ruleId,
                valid.replace("合法规则", "合法规则-改名"), adminToken);
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals("合法规则-改名", parse(updated.body()).path("data").path("name").asText());

        // 全量更新：显式 null 允许清空可空字段并切换规则类型（不被全局 NOT_NULL 策略保留旧值）
        String full = "{\"name\":\"全量规则\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":" + MAIN_B
                + ",\"giftSkuId\":" + GIFT + ",\"thresholdQty\":5,\"giftQty\":2,\"maxGiftQty\":3,"
                + "\"startTime\":\"2027-01-01 00:00:00\",\"endTime\":\"2027-12-31 23:59:59\",\"remark\":\"旧备注\"}";
        HttpResponse<String> createdFull = postJson("/api/v1/admin/products/promo-rules", full, adminToken);
        assertEquals(200, createdFull.statusCode(), createdFull.body());
        long fullId = parse(createdFull.body()).path("data").path("id").asLong();
        String cleared = "{\"name\":\"全量规则\",\"ruleType\":\"FULL_AMOUNT_GIFT\",\"mainSkuId\":null,\"giftSkuId\":"
                + GIFT + ",\"thresholdAmount\":\"100.00\",\"giftQty\":1,\"maxGiftQty\":null,"
                + "\"startTime\":null,\"endTime\":null,\"remark\":null}";
        HttpResponse<String> clearedResp = putJson("/api/v1/admin/products/promo-rules/" + fullId, cleared, adminToken);
        assertEquals(200, clearedResp.statusCode(), clearedResp.body());
        java.util.Map<String, Object> clearedRow = jdbcTemplate.queryForMap(
                "SELECT rule_type, main_sku_id, threshold_qty, threshold_amount, max_gift_qty, start_time, end_time, remark "
                        + "FROM biz_promo_gift_rule WHERE id = ?", fullId);
        assertEquals("FULL_AMOUNT_GIFT", clearedRow.get("rule_type"));
        assertEquals(null, clearedRow.get("main_sku_id"));
        assertEquals(null, clearedRow.get("threshold_qty"));
        assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) clearedRow.get("threshold_amount")));
        assertEquals(null, clearedRow.get("max_gift_qty"));
        assertEquals(null, clearedRow.get("start_time"));
        assertEquals(null, clearedRow.get("end_time"));
        assertEquals(null, clearedRow.get("remark"));
        assertEquals(200, postJson("/api/v1/admin/products/promo-rules/batch-delete",
                "{\"ids\":[" + fullId + "]}", adminToken).statusCode());

        // 删除后列表不再包含
        assertEquals(200, postJson("/api/v1/admin/products/promo-rules/batch-delete",
                "{\"ids\":[" + ruleId + "]}", adminToken).statusCode());
        assertTrue(!get("/api/v1/admin/products/promo-rules", adminToken).body().contains("合法规则-改名"));
    }

    @Test
    void giftSkuRequiresOnShelfSpuAndStoreAreaAllowance() throws Exception {
        seedData();
        String ownerToken = loginAndGetToken("13900009650");
        String adminToken = loginAndGetToken("13900009651");
        // 赠品1：SKU 仍 ON_SHELF 但所属 SPU 已下架
        seedSpu(9902, 9900, "赠品SPU下架", "ON_SHELF");
        seedSku(9836, 9902, "SPU下架赠品", new BigDecimal("24.00"), 1, null, "ON_SHELF");
        jdbcTemplate.update("UPDATE biz_product_spu SET status = 'OFF_SHELF' WHERE id = 9902");
        // 赠品2：SKU/SPU 均上架，但 ALLOW 白名单仅覆盖外省（未命中 → 跨区不可发）
        seedSpu(9903, 9900, "跨区赠品SPU", "ON_SHELF");
        seedSku(9837, 9903, "跨区白名单赠品", new BigDecimal("24.00"), 1, null, "ON_SHELF");
        seedAreaRule(9850, "SKU", 9837, "ALLOW", "440000", "440300");
        // 赠品3：SKU/SPU 均上架，但本店区域（330000/330100）命中 DENY
        seedSku(9838, 9903, "跨区禁售赠品", new BigDecimal("24.00"), 1, null, "ON_SHELF");
        seedAreaRule(9851, "SKU", 9838, "DENY", "330000", "330100");

        createRule(adminToken, "{\"name\":\"SPU下架赠品规则\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,"
                + "\"giftSkuId\":9836,\"thresholdQty\":5,\"giftQty\":1,\"stackable\":false}");
        createRule(adminToken, "{\"name\":\"跨区白名单赠品规则\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,"
                + "\"giftSkuId\":9837,\"thresholdQty\":5,\"giftQty\":1,\"stackable\":false}");
        createRule(adminToken, "{\"name\":\"跨区禁售赠品规则\",\"ruleType\":\"BUY_X_GIFT_Y\",\"mainSkuId\":9830,"
                + "\"giftSkuId\":9838,\"thresholdQty\":5,\"giftQty\":1,\"stackable\":false}");

        // 三条赠品规则均不满足发放条件：跳过但主品正常报价，gifts 为空
        JsonNode data = quoteData(ownerToken, quoteBody(MAIN_A, 5));
        assertEquals(0, data.path("gifts").size());
        assertEquals("50.00", data.path("goodsAmount").asText());
        assertEquals(1, data.path("items").size());
    }
}
