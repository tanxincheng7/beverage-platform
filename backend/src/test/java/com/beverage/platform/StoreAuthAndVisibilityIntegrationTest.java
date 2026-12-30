package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 3：门店入驻（PENDING、gcj02 坐标、提交人自动 OWNER）、认证审核与防扒价价格可见性。
 */
class StoreAuthAndVisibilityIntegrationTest extends CustomerIntegrationTestSupport {

    private static final String APPLY_JSON = """
            {"storeName":"IT-入驻门店","contactName":"李四","contactPhone":"13900009105",
             "provinceCode":"330000","provinceName":"浙江省","cityCode":"330100","cityName":"杭州市",
             "address":"杭州市西湖区测试路 1 号","lng":120.153576,"lat":30.287459,
             "coordinateSystem":"gcj02","storefrontUrl":"oss://placeholder/storefront.jpg",
             "licenseUrl":"oss://placeholder/license.jpg"}
            """;

    @Test
    void onboardingAuditAndWholesalePriceVisibility() throws Exception {
        long owner = 9105;
        long admin = 9106;
        createUser(owner, "13900009105", "入驻老板", null);
        createUser(admin, "13900009106", "审核管理员", null, "ADMIN");

        String ownerToken = loginAndGetToken("13900009105");

        // 入驻提交：默认 PENDING、坐标强制 gcj02、价格不可见
        HttpResponse<String> applied = postJson("/api/v1/customer/stores/apply", APPLY_JSON, ownerToken);
        assertEquals(200, applied.statusCode(), applied.body());
        JsonNode data = parse(applied.body()).path("data");
        long storeId = data.path("id").asLong();
        assertEquals("PENDING", data.path("authStatus").asText());
        assertEquals("gcj02", data.path("coordinateSystem").asText());
        assertFalse(data.path("wholesalePriceVisible").asBoolean());
        assertEquals("gcj02", jdbcTemplate.queryForObject(
                "SELECT coordinate_system FROM biz_store WHERE id = ?", String.class, storeId));
        assertEquals("PENDING", jdbcTemplate.queryForObject(
                "SELECT auth_status FROM biz_store WHERE id = ?", String.class, storeId));
        // 提交人自动绑定为 OWNER
        assertEquals("OWNER", jdbcTemplate.queryForObject(
                "SELECT member_role FROM biz_store_member WHERE store_id = ? AND user_id = ?", String.class, storeId, owner));

        // 非 gcj02 坐标系 → 422 STORE_422_002
        HttpResponse<String> badCoord = postJson("/api/v1/customer/stores/apply",
                APPLY_JSON.replace("\"gcj02\"", "\"wgs84\"").replace("IT-入驻门店", "IT-坏坐标系门店"), ownerToken);
        assertEquals(422, badCoord.statusCode(), badCoord.body());
        assertEquals("STORE_422_002", parse(badCoord.body()).path("code").asText());

        // 非法纬度（>90）→ 400 参数校验失败
        HttpResponse<String> badLat = postJson("/api/v1/customer/stores/apply",
                APPLY_JSON.replace("30.287459", "95.000000").replace("IT-入驻门店", "IT-非法纬度门店"), ownerToken);
        assertEquals(400, badLat.statusCode(), badLat.body());
        assertEquals("COMMON_400_001", parse(badLat.body()).path("code").asText());

        // 未认证（PENDING）： OWNER 查详情价格不可见
        JsonNode pendingDetail = parse(get("/api/v1/customer/stores/" + storeId, ownerToken).body()).path("data");
        assertFalse(pendingDetail.path("wholesalePriceVisible").asBoolean());

        // 后台 ADMIN 审核通过
        String adminToken = loginAndGetToken("13900009106");
        HttpResponse<String> approved = postJson("/api/v1/admin/customers/stores/" + storeId + "/audit",
                "{\"decision\":\"APPROVED\",\"remark\":\"资料齐全\"}", adminToken);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("APPROVED", approvedData.path("authStatus").asText());
        assertTrue(approvedData.path("wholesalePriceVisible").asBoolean());
        assertEquals("APPROVED", jdbcTemplate.queryForObject(
                "SELECT auth_status FROM biz_store WHERE id = ?", String.class, storeId));

        // 重复审核 → 409 STORE_409_003
        HttpResponse<String> auditAgain = postJson("/api/v1/admin/customers/stores/" + storeId + "/audit",
                "{\"decision\":\"REJECTED\"}", adminToken);
        assertEquals(409, auditAgain.statusCode(), auditAgain.body());
        assertEquals("STORE_409_003", parse(auditAgain.body()).path("code").asText());

        // 另一门店审核 REJECTED：价格仍不可见
        HttpResponse<String> applied2 = postJson("/api/v1/customer/stores/apply",
                APPLY_JSON.replace("IT-入驻门店", "IT-被拒门店").replace("120.153576", "120.200000"), ownerToken);
        long storeId2 = parse(applied2.body()).path("data").path("id").asLong();
        HttpResponse<String> rejected = postJson("/api/v1/admin/customers/stores/" + storeId2 + "/audit",
                "{\"decision\":\"REJECTED\",\"remark\":\"资质不符\"}", adminToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertFalse(parse(rejected.body()).path("data").path("wholesalePriceVisible").asBoolean());
        JsonNode rejectedDetail = parse(get("/api/v1/customer/stores/" + storeId2, ownerToken).body()).path("data");
        assertFalse(rejectedDetail.path("wholesalePriceVisible").asBoolean());

        // 后台列表与详情
        HttpResponse<String> list = get("/api/v1/admin/customers/stores?authStatus=APPROVED&keyword=IT-", adminToken);
        assertEquals(200, list.statusCode(), list.body());
        assertTrue(list.body().contains("\"id\":" + storeId), "后台列表应包含已通过门店");
        assertFalse(list.body().contains("\"id\":" + storeId2), "REJECTED 门店不应出现在 APPROVED 过滤结果");

        // 普通用户（无管理角色）访问后台接口 → 403 AUTH_403_001
        HttpResponse<String> forbidden = get("/api/v1/admin/customers/stores", ownerToken);
        assertEquals(403, forbidden.statusCode(), forbidden.body());
        assertEquals("AUTH_403_001", parse(forbidden.body()).path("code").asText());
    }
}
