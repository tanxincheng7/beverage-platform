package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 移动端支持：门店端分类列表、运费试算、订单分页列表 IDOR 隔离、微信登录 fail-closed 占位接口集成测试。
 */
class MobileReadAndWechatIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long OWNER = 9681L;
    private static final String OWNER_PHONE = "13900009681";
    private static final long OTHER_OWNER = 9682L;
    private static final String OTHER_OWNER_PHONE = "13900009682";
    private static final long STORE_A = 9301L;
    private static final long STORE_B = 9302L;
    private static final long SKU = 8500L;

    private void seedBase() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, OWNER_PHONE, "门店老板A", null);
        createUser(OTHER_OWNER, OTHER_OWNER_PHONE, "门店老板B", null);
        createOwnedStore(STORE_A, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        createOwnedStore(STORE_B, OTHER_OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(SKU, "测试饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, SKU, 10, 0, 10, 0);
    }

    @Test
    void storeCategoriesOnlyReturnEnabledCategoriesSorted() throws Exception {
        seedBase();
        jdbcTemplate.update("""
                INSERT INTO biz_category (id, parent_id, name, sort, status)
                VALUES (9910, 0, '碳酸饮料', 2, 'ENABLED'),
                       (9911, 0, '停用分类', 0, 'DISABLED'),
                       (9912, 0, '饮用水', 1, 'ENABLED')
                """);
        assertEquals(401, get("/api/v1/store/categories", null).statusCode());
        String token = loginAndGetToken(OWNER_PHONE);
        HttpResponse<String> resp = get("/api/v1/store/categories", token);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(3, data.size(), "仅返回启用分类（含 seedOrderProduct 的 9900）");
        assertEquals(9900L, data.get(0).path("id").asLong());
        assertEquals("测试分类", data.get(0).path("name").asText());
        assertEquals(9912L, data.get(1).path("id").asLong());
        assertEquals("饮用水", data.get(1).path("name").asText());
        assertEquals(9910L, data.get(2).path("id").asLong());
        assertEquals("碳酸饮料", data.get(2).path("name").asText());
        for (JsonNode category : data) {
            assertEquals("ENABLED", category.path("status").asText());
        }
        assertFalse(resp.body().contains("停用分类"));
    }

    @Test
    void freightPreviewUsesBackendPricingStoreAddressAndPickupZero() throws Exception {
        seedBase();
        seedFreightTemplate(9410L, "FIXED", bd("8.50"), null);
        String token = loginAndGetToken(OWNER_PHONE);

        HttpResponse<String> pickup = postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2)
                        + ",\"deliveryType\":\"STORE_PICKUP\",\"freightTemplateId\":9410}", token);
        assertEquals(200, pickup.statusCode(), pickup.body());
        JsonNode pickupData = parse(pickup.body()).path("data");
        assertEquals("20.00", pickupData.path("goodsAmount").asText());
        assertEquals("0.00", pickupData.path("freightAmount").asText());
        assertEquals("20.00", pickupData.path("totalAmount").asText());
        assertEquals("STORE_PICKUP", pickupData.path("deliveryType").asText());

        HttpResponse<String> delivery = postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2)
                        + ",\"deliveryType\":\"OWN_DELIVERY\",\"freightTemplateId\":9410}", token);
        assertEquals(200, delivery.statusCode(), delivery.body());
        JsonNode deliveryData = parse(delivery.body()).path("data");
        assertEquals("20.00", deliveryData.path("goodsAmount").asText());
        assertEquals("8.50", deliveryData.path("freightAmount").asText());
        assertEquals("28.50", deliveryData.path("totalAmount").asText());

        // 未传 freightTemplateId：与下单口径一致，运费 0.00
        HttpResponse<String> noTemplate = postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2) + ",\"deliveryType\":\"OWN_DELIVERY\"}", token);
        assertEquals(200, noTemplate.statusCode(), noTemplate.body());
        assertEquals("0.00", parse(noTemplate.body()).path("data").path("freightAmount").asText());

        // 参数校验与未登录
        assertEquals(400, postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2) + ",\"deliveryType\":\"BAD\"}", token).statusCode());
        assertEquals(400, postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":[],\"deliveryType\":\"STORE_PICKUP\"}", token).statusCode());
        assertEquals(401, postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2) + ",\"deliveryType\":\"STORE_PICKUP\"}", null).statusCode());
        // 不信任前端金额字段：传入伪造 goodsAmount/freightAmount 时仍按后端重算返回
        HttpResponse<String> tampered = postJson("/api/v1/store/orders/preview-freight",
                "{\"items\":" + itemsJson(SKU, 2)
                        + ",\"deliveryType\":\"OWN_DELIVERY\",\"freightTemplateId\":9410,"
                        + "\"goodsAmount\":\"0.01\",\"freightAmount\":\"0.00\"}", token);
        assertEquals(200, tampered.statusCode(), tampered.body());
        assertEquals("28.50", parse(tampered.body()).path("data").path("totalAmount").asText());
    }

    @Test
    void storeOrderPageIsScopedByCurrentStoreAndSupportsStatusPaging() throws Exception {
        seedBase();
        LocalDateTime t = LocalDateTime.of(2027, 1, 1, 10, 0, 0);
        seedBizOrder(9701L, "ORD-PAGE-A1", STORE_A, "IT-店铺9301", OWNER, "COMPLETED", "CASH",
                "OFFLINE_TRANSFER", null, "张三", "13800001111", "10.00", "0.00", "10.00", "10.00", "0.00",
                "A1", t, t);
        seedBizOrder(9702L, "ORD-PAGE-A2", STORE_A, "IT-店铺9301", OWNER, "WAIT_PAY", "CASH",
                "OFFLINE_TRANSFER", null, "张三", "13800001111", "10.00", "0.00", "10.00", "0.00", "0.00",
                "A2", t, null);
        seedBizOrder(9703L, "ORD-PAGE-A3", STORE_A, "IT-店铺9301", OWNER, "COMPLETED", "CASH",
                "OFFLINE_TRANSFER", null, "张三", "13800001111", "10.00", "0.00", "10.00", "10.00", "0.00",
                "A3", t.plusMinutes(1), t);
        seedBizOrder(9704L, "ORD-PAGE-B1", STORE_B, "IT-店铺9302", OTHER_OWNER, "COMPLETED", "CASH",
                "OFFLINE_TRANSFER", null, "李四", "13800002222", "10.00", "0.00", "10.00", "10.00", "0.00",
                "B1", t, t);

        String tokenA = loginAndGetToken(OWNER_PHONE);
        String tokenB = loginAndGetToken(OTHER_OWNER_PHONE);

        JsonNode page1 = parse(get("/api/v1/store/orders/page?status=COMPLETED&page=1&size=1", tokenA).body())
                .path("data");
        assertEquals(2, page1.path("total").asLong());
        assertEquals(1, page1.path("records").size());
        assertEquals(1, page1.path("page").asInt());
        assertEquals(1, page1.path("size").asInt());
        assertEquals(9703L, page1.path("records").get(0).path("id").asLong());
        assertEquals("COMPLETED", page1.path("records").get(0).path("status").asText());
        assertFalse(page1.toString().contains("ORD-PAGE-B1"));

        JsonNode page2 = parse(get("/api/v1/store/orders/page?status=COMPLETED&page=2&size=1", tokenA).body())
                .path("data");
        assertEquals(2, page2.path("total").asLong());
        assertEquals(9701L, page2.path("records").get(0).path("id").asLong());

        JsonNode allA = parse(get("/api/v1/store/orders/page?page=1&size=10", tokenA).body()).path("data");
        assertEquals(3, allA.path("total").asLong());
        for (JsonNode row : allA.path("records")) {
            assertEquals(STORE_A, row.path("storeId").asLong());
        }

        JsonNode allB = parse(get("/api/v1/store/orders/page?page=1&size=10", tokenB).body()).path("data");
        assertEquals(1, allB.path("total").asLong());
        assertEquals(9704L, allB.path("records").get(0).path("id").asLong());
        assertEquals(STORE_B, allB.path("records").get(0).path("storeId").asLong());

        // 跨门店详情 IDOR 仍被拦截
        HttpResponse<String> crossDetail = get("/api/v1/store/orders/9701", tokenB);
        assertEquals(403, crossDetail.statusCode(), crossDetail.body());
        assertEquals("ORDER_403_001", parse(crossDetail.body()).path("code").asText());

        // 非法参数
        assertEquals(400, get("/api/v1/store/orders/page?status=NOT_A_STATUS", tokenA).statusCode());
        assertEquals(400, get("/api/v1/store/orders/page?page=0", tokenA).statusCode());
        assertEquals(400, get("/api/v1/store/orders/page?size=101", tokenA).statusCode());
        assertEquals(401, get("/api/v1/store/orders/page", null).statusCode());
    }

    @Test
    void wechatLoginIsFailClosedWhenDisabledAndValidatesRequest() throws Exception {
        String body = "{\"clientType\":\"MINI\",\"code\":\"fake-code\"}";
        // 已从 Sa-Token 登录拦截排除：未登录访问应返回业务 fail-closed 400 而非 401
        HttpResponse<String> resp = postJson("/api/v1/auth/login/wechat", body, null);
        assertEquals(400, resp.statusCode(), resp.body());
        assertEquals("COMMON_400_003", parse(resp.body()).path("code").asText());
        assertTrue(parse(resp.body()).path("message").asText().contains("微信一键登录暂未开通"));
        assertTrue(parse(resp.body()).path("data").isNull(), "未启用时不得签发任何 token 或用户数据");

        HttpResponse<String> appResp = postJson("/api/v1/auth/login/wechat",
                "{\"clientType\":\"APP\",\"code\":\"fake-code\",\"bindPhone\":\"13900000000\"}", null);
        assertEquals(400, appResp.statusCode(), appResp.body());
        assertEquals("COMMON_400_003", parse(appResp.body()).path("code").asText());

        // 字段校验
        assertEquals(400, postJson("/api/v1/auth/login/wechat",
                "{\"clientType\":\"BAD\",\"code\":\"x\"}", null).statusCode());
        assertEquals(400, postJson("/api/v1/auth/login/wechat",
                "{\"clientType\":\"MINI\"}", null).statusCode());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_user WHERE wechat_openid_mp = 'fake-code' OR wechat_unionid = 'fake-code'",
                Integer.class));
    }
}
