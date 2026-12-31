package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1、2：多对多门店鉴权上下文切换、越权拦截、OWNER/STAFF 差异与子账号管理。
 */
class StoreContextIntegrationTest extends CustomerIntegrationTestSupport {

    @Test
    void ownerSwitchesBetweenTwoStores_andTamperedThirdStoreIsRejected() throws Exception {
        long owner = 9101;
        long otherOwner = 9102;
        createUser(owner, "13900009101", "老板甲", null);
        createUser(otherOwner, "13900009102", "其他老板", null);
        createStore(9201, "IT-门店A", owner, "APPROVED", "330000", "330100", null, null, null);
        createStore(9202, "IT-门店B", owner, "PENDING", "330000", "330100", null, null, null);
        createStore(9203, "IT-门店C", otherOwner, "APPROVED", "330000", "330100", null, null, null);
        createMember(9301, 9201, owner, "OWNER", "ENABLED", 1, "");
        createMember(9302, 9202, owner, "OWNER", "ENABLED", 0, "");

        String token = loginAndGetToken("13900009101");

        // 默认上下文解析为 is_default=1 的门店 A（OWNER 权限位）
        HttpResponse<String> ctxResp = get("/api/v1/auth/store-context", token);
        assertEquals(200, ctxResp.statusCode(), ctxResp.body());
        JsonNode ctx = parse(ctxResp.body()).path("data");
        assertEquals(9201L, ctx.path("currentStoreId").asLong());
        assertEquals("OWNER", ctx.path("memberRole").asText());
        assertEquals("APPROVED", ctx.path("storeAuthStatus").asText());
        assertTrue(ctx.path("canConfirmCredit").asBoolean());
        assertTrue(ctx.path("canViewBill").asBoolean());

        // 切换到 B 成功
        HttpResponse<String> switchB = postJson("/api/v1/auth/switch-store", "{\"storeId\":9202}", token);
        assertEquals(200, switchB.statusCode(), switchB.body());
        JsonNode ctxB = parse(switchB.body()).path("data");
        assertEquals(9202L, ctxB.path("currentStoreId").asLong());
        assertEquals("PENDING", ctxB.path("storeAuthStatus").asText());

        // 切换无权限的 C（请求体伪造 memberRole=OWNER 也必须被忽略）→ 403 AUTH_403_003
        HttpResponse<String> switchC = postJson("/api/v1/auth/switch-store",
                "{\"storeId\":9203,\"memberRole\":\"OWNER\",\"storeAuthStatus\":\"APPROVED\"}", token);
        assertEquals(403, switchC.statusCode(), switchC.body());
        assertEquals("AUTH_403_003", parse(switchC.body()).path("code").asText());

        // 篡改 storeId 越权查他店详情 → 403 STORE_403_001
        HttpResponse<String> tampered = get("/api/v1/customer/stores/9203", token);
        assertEquals(403, tampered.statusCode(), tampered.body());
        assertEquals("STORE_403_001", parse(tampered.body()).path("code").asText());

        // 自己名下门店详情可见
        HttpResponse<String> own = get("/api/v1/customer/stores/9201", token);
        assertEquals(200, own.statusCode(), own.body());
        assertEquals(9201L, parse(own.body()).path("data").path("id").asLong());

        // 我的门店列表含 2 家
        HttpResponse<String> mine = get("/api/v1/customer/my/stores", token);
        assertEquals(200, mine.statusCode(), mine.body());
        JsonNode stores = parse(mine.body()).path("data");
        assertEquals(2, stores.size());
        assertEquals(9201L, stores.get(0).path("storeId").asLong()); // is_default 优先
    }

    @Test
    void ownerUpdatesOwnStore_staffAndNonMemberDenied_bodyStoreIdTamperIgnored() throws Exception {
        long owner = 9107;
        long staff = 9108;
        long stranger = 9109;
        createUser(owner, "13900009107", "更新老板", null);
        createUser(staff, "13900009108", "更新店员", null);
        createUser(stranger, "13900009109", "无关用户", null);
        createStore(9206, "IT-更新门店", owner, "APPROVED", "330000", "330100", null, null, null);
        createStore(9207, "IT-旁观门店", owner, "APPROVED", "330000", "330100", null, null, null);
        createStore(9208, "IT-他人门店", stranger, "APPROVED", "330000", "330100", null, null, null);
        createMember(9306, 9206, owner, "OWNER", "ENABLED", 1, "");
        createMember(9307, 9206, staff, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        createMember(9308, 9207, owner, "OWNER", "ENABLED", 0, "");
        createMember(9309, 9208, stranger, "OWNER", "ENABLED", 1, "");

        String ownerToken = loginAndGetToken("13900009107");
        // OWNER 更新本店资料；请求体伪造 storeId=9207 应被忽略，仅更新路径门店 9206
        HttpResponse<String> updated = putJson("/api/v1/customer/stores/9206",
                "{\"storeName\":\"IT-更新门店-改名\",\"address\":\"新地址 2 号\",\"storeId\":9207}", ownerToken);
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals("IT-更新门店-改名", parse(updated.body()).path("data").path("storeName").asText());
        assertEquals("IT-更新门店-改名", jdbcTemplate.queryForObject(
                "SELECT store_name FROM biz_store WHERE id = 9206", String.class));
        assertEquals("新地址 2 号", jdbcTemplate.queryForObject(
                "SELECT address FROM biz_store WHERE id = 9206", String.class));
        assertEquals("IT-旁观门店", jdbcTemplate.queryForObject(
                "SELECT store_name FROM biz_store WHERE id = 9207", String.class));

        // STAFF 更新 → 403 AUTH_403_002（@RequireStoreOwner）
        String staffToken = loginAndGetToken("13900009108");
        HttpResponse<String> staffUpdate = putJson("/api/v1/customer/stores/9206", "{\"address\":\"x\"}", staffToken);
        assertEquals(403, staffUpdate.statusCode(), staffUpdate.body());
        assertEquals("AUTH_403_002", parse(staffUpdate.body()).path("code").asText());

        // 非本店成员越权更新 → 403 AUTH_403_003（服务层按路径 storeId 归属校验）
        String strangerToken = loginAndGetToken("13900009109");
        HttpResponse<String> strangerUpdate = putJson("/api/v1/customer/stores/9206", "{\"address\":\"x\"}", strangerToken);
        assertEquals(403, strangerUpdate.statusCode(), strangerUpdate.body());
        assertEquals("AUTH_403_003", parse(strangerUpdate.body()).path("code").asText());
        assertEquals("新地址 2 号", jdbcTemplate.queryForObject(
                "SELECT address FROM biz_store WHERE id = 9206", String.class));
    }

    @Test
    void ownerManagesStaffAndStaffIsDeniedOwnerEndpoints() throws Exception {
        long owner = 9103;
        long staff = 9104;
        createUser(owner, "13900009103", "老板乙", null);
        createUser(staff, "13900009104", "店员乙", null);
        createStore(9204, "IT-门店D", owner, "APPROVED", "330000", "330100", null, null, null);
        createMember(9303, 9204, owner, "OWNER", "ENABLED", 1, "");

        String ownerToken = loginAndGetToken("13900009103");
        assertEquals(200, postJson("/api/v1/auth/switch-store", "{\"storeId\":9204}", ownerToken).statusCode());

        // OWNER 按手机号新增 STAFF 子账号并设置权限位
        HttpResponse<String> add = postJson("/api/v1/customer/stores/9204/members",
                "{\"phone\":\"13900009104\",\"permissions\":[\"ORDER_VIEW\"]}", ownerToken);
        assertEquals(200, add.statusCode(), add.body());
        JsonNode member = parse(add.body()).path("data");
        long memberId = member.path("id").asLong();
        assertEquals("STAFF", member.path("memberRole").asText());
        assertEquals("ENABLED", member.path("status").asText());
        assertEquals(1, member.path("permissions").size());
        assertEquals("ORDER_VIEW", member.path("permissions").get(0).asText());
        assertEquals("STAFF", jdbcTemplate.queryForObject(
                "SELECT member_role FROM biz_store_member WHERE id = ?", String.class, memberId));

        // 重复添加同一手机号 → 409 STORE_409_005
        HttpResponse<String> dup = postJson("/api/v1/customer/stores/9204/members",
                "{\"phone\":\"13900009104\"}", ownerToken);
        assertEquals(409, dup.statusCode(), dup.body());
        assertEquals("STORE_409_005", parse(dup.body()).path("code").asText());

        // STAFF 登录：切换门店成功，但 OWNER 权限位全部为 false
        String staffToken = loginAndGetToken("13900009104");
        HttpResponse<String> staffSwitch = postJson("/api/v1/auth/switch-store", "{\"storeId\":9204}", staffToken);
        assertEquals(200, staffSwitch.statusCode(), staffSwitch.body());
        JsonNode staffCtx = parse(staffSwitch.body()).path("data");
        assertEquals("STAFF", staffCtx.path("memberRole").asText());
        assertFalse(staffCtx.path("canConfirmCredit").asBoolean());
        assertFalse(staffCtx.path("canViewBill").asBoolean());

        // STAFF 调 @RequireStoreOwner 接口（新增子账号 / 成员列表）→ 403 AUTH_403_002
        HttpResponse<String> staffAdd = postJson("/api/v1/customer/stores/9204/members",
                "{\"phone\":\"13900009104\"}", staffToken);
        assertEquals(403, staffAdd.statusCode(), staffAdd.body());
        assertEquals("AUTH_403_002", parse(staffAdd.body()).path("code").asText());
        HttpResponse<String> staffList = get("/api/v1/customer/stores/9204/members", staffToken);
        assertEquals(403, staffList.statusCode(), staffList.body());

        // OWNER 禁用子账号成功
        HttpResponse<String> disable = putJson("/api/v1/customer/stores/9204/members/" + memberId,
                "{\"status\":\"DISABLED\"}", ownerToken);
        assertEquals(200, disable.statusCode(), disable.body());
        assertEquals("DISABLED", parse(disable.body()).path("data").path("status").asText());

        // 被禁用后 STAFF 再切换门店 → 403 AUTH_403_003（成员必须为 ENABLED）
        HttpResponse<String> afterDisable = postJson("/api/v1/auth/switch-store", "{\"storeId\":9204}", staffToken);
        assertEquals(403, afterDisable.statusCode(), afterDisable.body());
        assertEquals("AUTH_403_003", parse(afterDisable.body()).path("code").asText());

        // OWNER 成员自身不允许被禁用/改权限 → 409 STORE_409_006
        Long ownerMemberId = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_store_member WHERE store_id = 9204 AND user_id = 9103", Long.class);
        HttpResponse<String> disableOwner = putJson("/api/v1/customer/stores/9204/members/" + ownerMemberId,
                "{\"status\":\"DISABLED\"}", ownerToken);
        assertEquals(409, disableOwner.statusCode(), disableOwner.body());
        assertEquals("STORE_409_006", parse(disableOwner.body()).path("code").asText());

        // 非法权限位 → 422 STORE_422_003
        HttpResponse<String> badPerm = putJson("/api/v1/customer/stores/9204/members/" + memberId,
                "{\"permissions\":[\"HACK_ALL\"]}", ownerToken);
        assertEquals(422, badPerm.statusCode(), badPerm.body());
        assertEquals("STORE_422_003", parse(badPerm.body()).path("code").asText());

        // 重新启用并更新权限位成功，STAFF 可再次切换
        HttpResponse<String> enable = putJson("/api/v1/customer/stores/9204/members/" + memberId,
                "{\"status\":\"ENABLED\",\"permissions\":[\"ORDER_VIEW\",\"ORDER_PLACE\"]}", ownerToken);
        assertEquals(200, enable.statusCode(), enable.body());
        assertEquals(2, parse(enable.body()).path("data").path("permissions").size());
        assertEquals(200, postJson("/api/v1/auth/switch-store", "{\"storeId\":9204}", staffToken).statusCode());
    }
}
