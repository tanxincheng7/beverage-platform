package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 4：4 级专属价格责任链 STORE_SPECIFIC > TIER_REGION(含细化优先级) > LADDER(边界 9/10/49/50) > BASE。
 */
class ProductPricingEngineIntegrationTest extends ProductIntegrationTestSupport {

    private static final long STORE = 9730;
    private static final long SKU = 9810;

    @Test
    void priceChainPriorityAndLadderBoundaries() throws Exception {
        createUser(9630, "13900009630", "VIP 老板", null);
        createOwnedStore(STORE, 9630, "APPROVED", "330000", "330100", "VIP", 1);
        seedSimpleProduct(SKU, "测试可乐整箱", new BigDecimal("36.00"), 1, null);

        // 第 1 级：单店专属价
        seedStorePrice(9910, SKU, STORE, new BigDecimal("30.00"), null, null);
        // 第 2 级：客户等级/区域价（多种粒度并存验证细化优先级）
        seedTierPrice(9911, SKU, "VIP", "", "", new BigDecimal("33.00"), 0);            // tier only
        seedTierPrice(9912, SKU, "", "330000", "", new BigDecimal("34.00"), 0);         // province only
        seedTierPrice(9913, SKU, "VIP", "330000", "", new BigDecimal("32.00"), 0);      // tier + province
        seedTierPrice(9914, SKU, "VIP", "", "330100", new BigDecimal("31.00"), 0);      // tier + city（最高）
        seedTierPrice(9915, SKU, "", "330000", "330100", new BigDecimal("33.50"), 0);   // city only
        // 第 3 级：整箱阶梯价（9/10/49/50 边界）
        seedLadderPrice(9920, SKU, 1, 9, new BigDecimal("35.00"));
        seedLadderPrice(9921, SKU, 10, 49, new BigDecimal("33.00"));
        seedLadderPrice(9922, SKU, 50, null, new BigDecimal("31.50"));

        String token = loginAndGetToken("13900009630");

        // 先命中 STORE_SPECIFIC
        JsonNode q1 = quoteItem(token, SKU, 10);
        assertEquals("30.00", q1.path("unitPrice").asText());
        assertEquals("STORE_SPECIFIC", q1.path("priceType").asText());
        assertEquals(9910L, q1.path("matchedRuleId").asLong());
        assertEquals("300.00", q1.path("lineAmount").asText());
        assertTrue(q1.path("unitPrice").isString(), "BigDecimal 必须输出为 JSON 字符串");

        // 移除单店专属价 → 命中 TIER_REGION 最高细化优先级 (tier+city) 9914
        jdbcTemplate.update("DELETE FROM biz_sku_store_price WHERE id = 9910");
        JsonNode q2 = quoteItem(token, SKU, 10);
        assertEquals("31.00", q2.path("unitPrice").asText());
        assertEquals("TIER_REGION", q2.path("priceType").asText());
        assertEquals(9914L, q2.path("matchedRuleId").asLong());

        // 删除 (tier+city) → 命中 (tier+province) 9913
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price WHERE id = 9914");
        JsonNode q3 = quoteItem(token, SKU, 10);
        assertEquals("32.00", q3.path("unitPrice").asText());
        assertEquals(9913L, q3.path("matchedRuleId").asLong());

        // 删除 (tier+province) → 命中 (tier only) 9911（优先于 city only 33.50 / province only 34.00）
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price WHERE id = 9913");
        JsonNode q4 = quoteItem(token, SKU, 10);
        assertEquals("33.00", q4.path("unitPrice").asText());
        assertEquals(9911L, q4.path("matchedRuleId").asLong());

        // 删除 (tier only) 与 (city only) → 命中 (province only) 9912
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price WHERE id IN (9911, 9915)");
        JsonNode q5 = quoteItem(token, SKU, 10);
        assertEquals("34.00", q5.path("unitPrice").asText());
        assertEquals(9912L, q5.path("matchedRuleId").asLong());

        // 移除全部 TIER_REGION → 命中 LADDER，验证阶梯边界 9/10/49/50
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price WHERE id = 9912");
        JsonNode l9 = quoteItem(token, SKU, 9);
        assertEquals("LADDER", l9.path("priceType").asText());
        assertEquals("35.00", l9.path("unitPrice").asText());
        assertEquals(9920L, l9.path("matchedRuleId").asLong());
        assertEquals("315.00", l9.path("lineAmount").asText());

        JsonNode l10 = quoteItem(token, SKU, 10);
        assertEquals("33.00", l10.path("unitPrice").asText());
        assertEquals(9921L, l10.path("matchedRuleId").asLong());
        assertEquals("330.00", l10.path("lineAmount").asText());

        JsonNode l49 = quoteItem(token, SKU, 49);
        assertEquals("33.00", l49.path("unitPrice").asText());
        assertEquals(9921L, l49.path("matchedRuleId").asLong());

        JsonNode l50 = quoteItem(token, SKU, 50);
        assertEquals("31.50", l50.path("unitPrice").asText());
        assertEquals(9922L, l50.path("matchedRuleId").asLong());
        assertEquals("1575.00", l50.path("lineAmount").asText());

        // 移除全部阶梯价 → 命中 BASE（matchedRuleId=null）
        jdbcTemplate.update("DELETE FROM biz_sku_ladder_price WHERE sku_id = ?", SKU);
        JsonNode base = quoteItem(token, SKU, 10);
        assertEquals("BASE", base.path("priceType").asText());
        assertEquals("36.00", base.path("unitPrice").asText());
        assertEquals("360.00", base.path("lineAmount").asText());
        assertTrue(base.path("matchedRuleId").isNull());
    }

    private JsonNode quoteItem(String token, long skuId, int qty) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/store/products/quote", quoteBody(skuId, qty), token);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data").path("items").get(0);
    }
}
