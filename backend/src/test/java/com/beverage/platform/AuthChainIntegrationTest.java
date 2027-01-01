package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 冒烟项 3：Sa-Token + Redis 7 + Jackson 3
 * 登录 → Redis 存会话 → 读取 Session → 权限校验 → 登出 全链路。
 */
class AuthChainIntegrationTest extends BaseIntegrationTest {

    @Test
    void fullChainLoginSessionPermissionLogout() throws Exception {
        // 1) 登录
        String token = loginAndGetToken(USER_WITH_PERM_PHONE);
        assertFalse(token.isBlank(), "登录应返回 token");

        // 2) 登录态确实写入 Redis 7（键中包含 token）
        Set<String> keys = stringRedisTemplate.keys("satoken*");
        assertNotNull(keys, "Redis 应可读取 satoken* 键");
        String tokenKey = keys.stream()
                .filter(k -> k.contains(token))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Redis 中未找到 token 对应会话键，keys=" + keys));

        // 3) 读取 Session + 权限校验（接口带 @SaCheckPermission("auth:smoke")）
        HttpResponse<String> smoke = get("/api/v1/auth/smoke", token);
        assertEquals(200, smoke.statusCode(), smoke.body());
        JsonNode body = parse(smoke.body());
        assertEquals("0", body.path("code").asText(), smoke.body());
        assertEquals(String.valueOf(USER_WITH_PERM_ID), body.path("data").path("loginId").asText());
        assertEquals("冒烟-有权限用户", body.path("data").path("nickname").asText(), "Session 中的 nickname 应可读取");
        assertEquals(token, body.path("data").path("tokenValue").asText());

        // 3.1) 当前登录用户信息与角色列表（管理后台按角色过滤菜单/路由）
        HttpResponse<String> me = get("/api/v1/auth/me", token);
        assertEquals(200, me.statusCode(), me.body());
        JsonNode meData = parse(me.body()).path("data");
        assertEquals(USER_WITH_PERM_ID, meData.path("userId").asLong());
        assertEquals("冒烟-有权限用户", meData.path("nickname").asText());
        assertTrue(meData.path("roles").toString().contains("SMOKE_TEST_ROLE"), me.body());

        // 4) 登出：Redis 会话键被删除，旧 token 失效
        HttpResponse<String> logout = postEmpty("/api/v1/auth/logout", token);
        assertEquals(200, logout.statusCode(), logout.body());
        assertFalse(Boolean.TRUE.equals(stringRedisTemplate.hasKey(tokenKey)), "登出后 Redis token 键应删除");

        HttpResponse<String> afterLogout = get("/api/v1/auth/smoke", token);
        assertEquals(401, afterLogout.statusCode(), afterLogout.body());
        assertEquals("AUTH_401_001", parse(afterLogout.body()).path("code").asText());
    }

    @Test
    void userWithoutPermissionGets403() throws Exception {
        String token = loginAndGetToken(USER_NO_PERM_PHONE);
        HttpResponse<String> resp = get("/api/v1/auth/smoke", token);
        assertEquals(403, resp.statusCode(), resp.body());
        assertEquals("AUTH_403_001", parse(resp.body()).path("code").asText(), resp.body());
        postEmpty("/api/v1/auth/logout", token);
    }

    @Test
    void requestWithoutTokenGets401() throws Exception {
        HttpResponse<String> resp = get("/api/v1/auth/smoke", null);
        assertEquals(401, resp.statusCode(), resp.body());
        JsonNode body = parse(resp.body());
        assertEquals("AUTH_401_001", body.path("code").asText());
        assertTrue(body.has("timestamp"), "ApiResult 应包含 timestamp");
    }

    @Test
    void wrongPasswordGets401() throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + USER_WITH_PERM_PHONE + "\",\"password\":\"wrong-pwd\"}", null);
        assertEquals(401, resp.statusCode(), resp.body());
        assertEquals("AUTH_401_002", parse(resp.body()).path("code").asText());
    }

    @Test
    void blankPhoneGets400ValidationError() throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/auth/login",
                "{\"phone\":\"\",\"password\":\"x\"}", null);
        assertEquals(400, resp.statusCode(), resp.body());
        assertEquals("COMMON_400_001", parse(resp.body()).path("code").asText());
    }
}
