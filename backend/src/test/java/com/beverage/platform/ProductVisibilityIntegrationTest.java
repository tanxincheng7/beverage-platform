package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2：防扒价——未认证门店（PENDING/REJECTED）所有价格字段后端置 null，报价 400 STORE_400_001；APPROVED 正常返回两位小数字符串。
 */
class ProductVisibilityIntegrationTest extends ProductIntegrationTestSupport {

    @Test
    void unapprovedStoresGetNullPricesAndQuoteRejected_approvedGetsFormattedPrices() throws Exception {
        createUser(9610, "13900009610", "待审核老板", null);
        createUser(9611, "13900009611", "被拒老板", null);
        createUser(9612, "13900009612", "已认证老板", null);
        createOwnedStore(9710, 9610, "PENDING", "330000", "330100", "STANDARD", 1);
        createOwnedStore(9711, 9611, "REJECTED", "330000", "330100", "STANDARD", 1);
        createOwnedStore(9712, 9612, "APPROVED", "330000", "330100", "STANDARD", 1);

        seedSimpleProduct(9800, "测试饮料整箱", new BigDecimal("36.00"), 1, null);
        seedLadderPrice(9970, 9800, 1, 9, new BigDecimal("35.00"));
        seedStorePrice(9971, 9800, 9712, new BigDecimal("33.00"), null, null);

        // PENDING：列表/详情价格字段全部 null；报价 400 STORE_400_001
        String pendingToken = loginAndGetToken("13900009610");
        HttpResponse<String> pList = get("/api/v1/store/products", pendingToken);
        assertEquals(200, pList.statusCode(), pList.body());
        JsonNode pItem = parse(pList.body()).path("data").get(0);
        assertEquals("测试饮料整箱", pItem.path("skuName").asText());
        assertTrue(pItem.path("basePrice").isNull(), "PENDING 门店列表 basePrice 必须为 null: " + pList.body());
        assertFalse(pItem.path("wholesalePriceVisible").asBoolean());
        assertFalse(pList.body().contains("36.00") || pList.body().contains("35.00"));

        HttpResponse<String> pDetail = get("/api/v1/store/products/9800", pendingToken);
        assertEquals(200, pDetail.statusCode(), pDetail.body());
        JsonNode pDetailNode = parse(pDetail.body()).path("data");
        assertTrue(pDetailNode.path("basePrice").isNull());
        assertTrue(pDetailNode.path("storeSpecificPrice").isNull());
        assertTrue(pDetailNode.path("ladderPrices").isNull());
        assertEquals("测试饮料整箱", pDetailNode.path("skuName").asText());
        assertFalse(pDetailNode.path("wholesalePriceVisible").asBoolean());

        HttpResponse<String> pQuote = postJson("/api/v1/store/products/quote", quoteBody(9800, 1), pendingToken);
        assertEquals(400, pQuote.statusCode(), pQuote.body());
        assertEquals("STORE_400_001", parse(pQuote.body()).path("code").asText());

        // REJECTED：同样脱敏与拦截
        String rejectedToken = loginAndGetToken("13900009611");
        JsonNode rItem = parse(get("/api/v1/store/products", rejectedToken).body()).path("data").get(0);
        assertTrue(rItem.path("basePrice").isNull());
        HttpResponse<String> rQuote = postJson("/api/v1/store/products/quote", quoteBody(9800, 1), rejectedToken);
        assertEquals(400, rQuote.statusCode(), rQuote.body());
        assertEquals("STORE_400_001", parse(rQuote.body()).path("code").asText());

        // APPROVED：正常返回两位小数字符串（BigDecimal 全局序列化）
        String approvedToken = loginAndGetToken("13900009612");
        HttpResponse<String> aList = get("/api/v1/store/products", approvedToken);
        assertEquals(200, aList.statusCode(), aList.body());
        JsonNode aItem = parse(aList.body()).path("data").get(0);
        assertTrue(aItem.path("basePrice").isString());
        assertEquals("36.00", aItem.path("basePrice").asText());
        assertTrue(aItem.path("wholesalePriceVisible").asBoolean());

        JsonNode aDetail = parse(get("/api/v1/store/products/9800", approvedToken).body()).path("data");
        assertEquals("36.00", aDetail.path("basePrice").asText());
        assertEquals("33.00", aDetail.path("storeSpecificPrice").asText());
        assertEquals("35.00", aDetail.path("ladderPrices").get(0).path("price").asText());
        assertTrue(aDetail.path("wholesalePriceVisible").asBoolean());

        HttpResponse<String> aQuote = postJson("/api/v1/store/products/quote", quoteBody(9800, 1), approvedToken);
        assertEquals(200, aQuote.statusCode(), aQuote.body());
        JsonNode qItem = parse(aQuote.body()).path("data").path("items").get(0);
        assertTrue(qItem.path("unitPrice").isString());
        assertEquals("33.00", qItem.path("unitPrice").asText());
        assertEquals("33.00", qItem.path("lineAmount").asText());
        assertEquals("STORE_SPECIFIC", qItem.path("priceType").asText());
        assertEquals("33.00", parse(aQuote.body()).path("data").path("goodsAmount").asText());
    }
}
