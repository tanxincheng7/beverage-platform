package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * SFA 名下门店列表 + 代下单选品/报价接口集成测试：
 * SALESMAN 强制仅本人名下门店、关键词分页；跨门店访问产品/报价 403 SFA_403_001；
 * 复用区域限售与未认证防扒价；管理角色仅扩大列表范围不绕过报价归属校验。
 */
class SfaStoreCatalogIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long S1 = 9141L;
    private static final String S1_PHONE = "13900009141";
    private static final long S2 = 9142L;
    private static final String S2_PHONE = "13900009142";
    private static final long MANAGER = 9143L;
    private static final String MANAGER_PHONE = "13900009143";
    private static final long SUPER = 9144L;
    private static final String SUPER_PHONE = "13900009144";
    private static final long STORE_OWNER = 9145L;
    private static final String STORE_OWNER_PHONE = "13900009145";

    private static final long STORE_A = 9241L;
    private static final long STORE_B = 9242L;
    private static final long STORE_PENDING = 9243L;
    private static final long STORE_C = 9244L;

    private static final long SKU_OK = 8511L;
    private static final long SKU_AREA_DENIED = 8512L;

    @BeforeEach
    void seedSfaCatalog() {
        createUser(S1, S1_PHONE, "业务员甲", "330000", "SALESMAN");
        createUser(S2, S2_PHONE, "业务员乙", "320000", "SALESMAN");
        createUser(MANAGER, MANAGER_PHONE, "销售经理", null, "SALES_MANAGER");
        createUser(SUPER, SUPER_PHONE, "超级管理员", null, "SUPER_ADMIN");
        createUser(STORE_OWNER, STORE_OWNER_PHONE, "门店老板", null, "STORE_OWNER");

        LocalDateTime now = LocalDateTime.now();
        createStore(STORE_A, "IT-SFA-A", STORE_OWNER, "APPROVED", "330000", "330100", S1, now.minusDays(5), null);
        createStore(STORE_B, "IT-SFA-B", STORE_OWNER, "APPROVED", "320000", "320100", S2, now.minusDays(5), null);
        createStore(STORE_PENDING, "IT-SFA-PENDING", STORE_OWNER, "PENDING", "330000", "330100", S1, now.minusDays(5), null);
        createStore(STORE_C, "IT-SFA-C", STORE_OWNER, "APPROVED", "330000", "330100", S1, now.minusDays(5), null);
        jdbcTemplate.update("UPDATE biz_store SET lng = NULL, lat = NULL WHERE id = ?", STORE_PENDING);
        jdbcTemplate.update("UPDATE biz_store SET province_name = '浙江省', city_name = '杭州市' WHERE province_code = '330000'");
        jdbcTemplate.update("UPDATE biz_store SET province_name = '江苏省', city_name = '南京市' WHERE province_code = '320000'");

        seedOrderProduct(SKU_OK, "测试可售饮料", new BigDecimal("10.00"), 1);
        seedOrderProduct(SKU_AREA_DENIED, "测试限售饮料", new BigDecimal("20.00"), 2);
        seedStoreAreaRule(8611L, SKU_AREA_DENIED, "DENY", "330000", "");
    }

    @Test
    void salesmanStoreListForcesOwnershipAndSupportsKeywordAndPagination() throws Exception {
        String s1Token = loginAndGetToken(S1_PHONE);
        String s2Token = loginAndGetToken(S2_PHONE);

        HttpResponse<String> page1 = get("/api/v1/sfa/stores?page=1&size=2", s1Token);
        assertEquals(200, page1.statusCode(), page1.body());
        JsonNode data1 = parse(page1.body()).path("data");
        assertEquals(3, data1.path("total").asLong());
        assertEquals(1, data1.path("page").asInt());
        assertEquals(2, data1.path("size").asInt());
        assertEquals(2, data1.path("records").size());
        for (JsonNode row : data1.path("records")) {
            assertEquals(S1, row.path("salesmanId").asLong());
            assertFalse(row.path("storeName").asText().equals("IT-SFA-B"));
        }
        JsonNode pending = findByStoreId(data1.path("records"), STORE_PENDING);
        assertFalse(pending.path("hasCoords").asBoolean());
        assertEquals("PENDING", pending.path("authStatus").asText());
        assertEquals("浙江省", pending.path("provinceName").asText());
        assertEquals("杭州市", pending.path("cityName").asText());

        HttpResponse<String> page2 = get("/api/v1/sfa/stores?page=2&size=2", s1Token);
        assertEquals(200, page2.statusCode(), page2.body());
        JsonNode data2 = parse(page2.body()).path("data");
        assertEquals(3, data2.path("total").asLong());
        assertEquals(1, data2.path("records").size());
        JsonNode storeA = findByStoreId(data2.path("records"), STORE_A);
        assertEquals("IT-SFA-A", storeA.path("storeName").asText());
        assertTrue(storeA.path("hasCoords").asBoolean());
        assertEquals("浙江省", storeA.path("provinceName").asText());
        assertEquals("杭州市", storeA.path("cityName").asText());
        assertEquals("APPROVED", storeA.path("authStatus").asText());

        String keyword = URLEncoder.encode("IT-SFA-A", StandardCharsets.UTF_8);
        HttpResponse<String> filtered = get("/api/v1/sfa/stores?keyword=" + keyword, s1Token);
        assertEquals(200, filtered.statusCode(), filtered.body());
        JsonNode filteredData = parse(filtered.body()).path("data");
        assertEquals(1, filteredData.path("total").asLong());
        assertEquals(STORE_A, filteredData.path("records").get(0).path("id").asLong());

        HttpResponse<String> s2List = get("/api/v1/sfa/stores", s2Token);
        assertEquals(200, s2List.statusCode(), s2List.body());
        JsonNode s2Data = parse(s2List.body()).path("data");
        assertEquals(1, s2Data.path("total").asLong());
        assertEquals(STORE_B, s2Data.path("records").get(0).path("id").asLong());

        // 管理角色可看全部门店且可代下单选品/报价（普通业务员仍强校验归属）
        String managerToken = loginAndGetToken(MANAGER_PHONE);
        HttpResponse<String> managerList = get("/api/v1/sfa/stores?size=100", managerToken);
        assertEquals(200, managerList.statusCode(), managerList.body());
        assertEquals(4, parse(managerList.body()).path("data").path("total").asLong());
        String superToken = loginAndGetToken(SUPER_PHONE);
        HttpResponse<String> superList = get("/api/v1/sfa/stores?size=100", superToken);
        assertEquals(200, superList.statusCode(), superList.body());
        assertEquals(4, parse(superList.body()).path("data").path("total").asLong());

        HttpResponse<String> ownerDenied = get("/api/v1/sfa/stores", loginAndGetToken(STORE_OWNER_PHONE));
        assertEquals(403, ownerDenied.statusCode(), ownerDenied.body());
        assertEquals("AUTH_403_001", parse(ownerDenied.body()).path("code").asText());

        assertEquals(401, get("/api/v1/sfa/stores", null).statusCode());
        assertEquals(400, get("/api/v1/sfa/stores?page=0", s1Token).statusCode());
        assertEquals(400, get("/api/v1/sfa/stores?page=2147483647&size=2", s1Token).statusCode());
        assertEquals(400, get("/api/v1/sfa/stores?size=101", s1Token).statusCode());
    }

    @Test
    void productsAndQuoteEnforceOwnershipAreaAndWholesalePricePolicies() throws Exception {
        String s1Token = loginAndGetToken(S1_PHONE);
        String s2Token = loginAndGetToken(S2_PHONE);
        String managerToken = loginAndGetToken(MANAGER_PHONE);

        HttpResponse<String> productsA = get("/api/v1/sfa/stores/" + STORE_A + "/products", s1Token);
        assertEquals(200, productsA.statusCode(), productsA.body());
        JsonNode productList = parse(productsA.body()).path("data");
        assertEquals(1, productList.size());
        assertEquals(SKU_OK, productList.get(0).path("skuId").asLong());
        assertEquals("10.00", productList.get(0).path("basePrice").asText());
        assertTrue(productList.get(0).path("wholesalePriceVisible").asBoolean());

        // 未认证门店：列表可看但价格脱敏（basePrice null / wholesalePriceVisible=false）
        HttpResponse<String> productsPending = get("/api/v1/sfa/stores/" + STORE_PENDING + "/products", s1Token);
        assertEquals(200, productsPending.statusCode(), productsPending.body());
        JsonNode pendingList = parse(productsPending.body()).path("data");
        assertEquals(1, pendingList.size());
        assertTrue(pendingList.get(0).path("basePrice").isNull());
        assertFalse(pendingList.get(0).path("wholesalePriceVisible").asBoolean());

        // 非归属普通业务员访问选品/报价 403 SFA_403_001；SALES_MANAGER / SUPER_ADMIN 与列表口径一致可访问
        HttpResponse<String> denied = get("/api/v1/sfa/stores/" + STORE_A + "/products", s2Token);
        assertEquals(403, denied.statusCode(), denied.body());
        assertEquals("SFA_403_001", parse(denied.body()).path("code").asText());
        HttpResponse<String> deniedQuote = postJson("/api/v1/sfa/stores/" + STORE_A + "/quote",
                "{\"items\":[{\"skuId\":" + SKU_OK + ",\"qty\":1}]}", s2Token);
        assertEquals(403, deniedQuote.statusCode(), deniedQuote.body());
        assertEquals("SFA_403_001", parse(deniedQuote.body()).path("code").asText());

        String superToken = loginAndGetToken(SUPER_PHONE);
        for (String managerTokenValue : new String[] {managerToken, superToken}) {
            HttpResponse<String> managerProducts = get("/api/v1/sfa/stores/" + STORE_A + "/products",
                    managerTokenValue);
            assertEquals(200, managerProducts.statusCode(), managerProducts.body());
            assertEquals(1, parse(managerProducts.body()).path("data").size());
            HttpResponse<String> managerQuote = postJson("/api/v1/sfa/stores/" + STORE_A + "/quote",
                    "{\"items\":[{\"skuId\":" + SKU_OK + ",\"qty\":2}]}", managerTokenValue);
            assertEquals(200, managerQuote.statusCode(), managerQuote.body());
            assertEquals("20.00", parse(managerQuote.body()).path("data").path("totalAmount").asText());
        }

        // 报价：后端 4 级价重算，不接受前端金额字段
        HttpResponse<String> quoteA = postJson("/api/v1/sfa/stores/" + STORE_A + "/quote",
                "{\"items\":[{\"skuId\":" + SKU_OK + ",\"qty\":2}]}", s1Token);
        assertEquals(200, quoteA.statusCode(), quoteA.body());
        JsonNode quoteData = parse(quoteA.body()).path("data");
        assertEquals("20.00", quoteData.path("goodsAmount").asText());
        assertEquals("20.00", quoteData.path("totalAmount").asText());
        assertEquals(1, quoteData.path("items").size());
        assertEquals("10.00", quoteData.path("items").get(0).path("unitPrice").asText());
        assertEquals("20.00", quoteData.path("items").get(0).path("lineAmount").asText());

        // 区域限售 SKU：A 门店不可报价，B 门店可报价
        HttpResponse<String> areaDenied = postJson("/api/v1/sfa/stores/" + STORE_A + "/quote",
                "{\"items\":[{\"skuId\":" + SKU_AREA_DENIED + ",\"qty\":2}]}", s1Token);
        assertEquals(422, areaDenied.statusCode(), areaDenied.body());
        assertEquals("PRODUCT_422_001", parse(areaDenied.body()).path("code").asText());
        HttpResponse<String> areaAllowed = postJson("/api/v1/sfa/stores/" + STORE_B + "/quote",
                "{\"items\":[{\"skuId\":" + SKU_AREA_DENIED + ",\"qty\":2}]}", s2Token);
        assertEquals(200, areaAllowed.statusCode(), areaAllowed.body());
        assertEquals("40.00", parse(areaAllowed.body()).path("data").path("goodsAmount").asText());

        // 未认证门店防扒价：报价 400 STORE_400_001
        HttpResponse<String> hidden = postJson("/api/v1/sfa/stores/" + STORE_PENDING + "/quote",
                "{\"items\":[{\"skuId\":" + SKU_OK + ",\"qty\":1}]}", s1Token);
        assertEquals(400, hidden.statusCode(), hidden.body());
        assertEquals("STORE_400_001", parse(hidden.body()).path("code").asText());

        // 空 items 400
        HttpResponse<String> empty = postJson("/api/v1/sfa/stores/" + STORE_A + "/quote",
                "{\"items\":[]}", s1Token);
        assertEquals(400, empty.statusCode(), empty.body());
    }

    private static JsonNode findByStoreId(JsonNode records, long storeId) {
        for (JsonNode row : records) {
            if (row.path("id").asLong() == storeId) {
                return row;
            }
        }
        throw new AssertionError("store not found in response: " + storeId);
    }
}
