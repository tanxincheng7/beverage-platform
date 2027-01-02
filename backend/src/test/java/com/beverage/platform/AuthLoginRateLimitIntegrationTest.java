package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import tools.jackson.databind.JsonNode;

/**
 * 登录防撞库限流集成测试：
 * 同一手机号连续失败 5 次锁定 15 分钟（第 6 次即使密码正确也被拒 429）；登录成功清零计数；
 * 账号不存在与密码错误统一 AUTH_401_002 防枚举。
 */
class AuthLoginRateLimitIntegrationTest extends CustomerIntegrationTestSupport {

    private static final long USER_ID = 9190L;
    private static final String PHONE = "13900009190";
    private static final String MISSING_PHONE = "13900009199";
    private static final String FAIL_PREFIX = "auth:login:fail:";
    private static final String LOCK_PREFIX = "auth:login:lock:";

    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    @AfterEach
    void cleanRateLimitKeys() {
        stringRedisTemplate.delete(FAIL_PREFIX + PHONE);
        stringRedisTemplate.delete(LOCK_PREFIX + PHONE);
        stringRedisTemplate.delete(FAIL_PREFIX + MISSING_PHONE);
        stringRedisTemplate.delete(LOCK_PREFIX + MISSING_PHONE);
    }

    @Test
    void locksPhoneFor15MinutesAfterFiveConsecutiveFailuresAndRejectsCorrectPassword() throws Exception {
        createUser(USER_ID, PHONE, "限流测试用户", null);
        // 账号不存在与密码错误统一返回 AUTH_401_002，不区分原因防枚举
        HttpResponse<String> missing = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + MISSING_PHONE + "\",\"password\":\"" + RAW_PASSWORD + "\"}", null);
        assertEquals(401, missing.statusCode(), missing.body());
        JsonNode missingBody = parse(missing.body());
        assertEquals("AUTH_401_002", missingBody.path("code").asText());

        for (int attempt = 1; attempt <= 4; attempt++) {
            HttpResponse<String> wrong = postJson("/api/v1/auth/login",
                    "{\"phone\":\"" + PHONE + "\",\"password\":\"WrongPass@1\"}", null);
            assertEquals(401, wrong.statusCode(), "第 " + attempt + " 次失败响应: " + wrong.body());
            JsonNode wrongBody = parse(wrong.body());
            assertEquals("AUTH_401_002", wrongBody.path("code").asText());
            assertEquals(missingBody.path("message").asText(), wrongBody.path("message").asText(),
                    "密码错误与账号不存在必须返回相同文案");
        }
        assertEquals("4", stringRedisTemplate.opsForValue().get(FAIL_PREFIX + PHONE));
        Long ttl = stringRedisTemplate.getExpire(FAIL_PREFIX + PHONE);
        assertTrue(ttl != null && ttl > 0 && ttl <= 900, "失败计数应设置 15 分钟 TTL");

        HttpResponse<String> fifth = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + PHONE + "\",\"password\":\"WrongPass@1\"}", null);
        assertEquals(429, fifth.statusCode(), fifth.body());
        assertEquals("COMMON_429_001", parse(fifth.body()).path("code").asText());
        assertTrue(Boolean.TRUE.equals(stringRedisTemplate.hasKey(LOCK_PREFIX + PHONE)));
        Long lockTtl = stringRedisTemplate.getExpire(LOCK_PREFIX + PHONE);
        assertTrue(lockTtl != null && lockTtl > 0 && lockTtl <= 900, "锁定 TTL 应为 15 分钟");

        // 第 6 次即便密码正确，锁定期间仍被拒绝
        HttpResponse<String> correctWhileLocked = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + PHONE + "\",\"password\":\"" + RAW_PASSWORD + "\"}", null);
        assertEquals(429, correctWhileLocked.statusCode(), correctWhileLocked.body());
        assertEquals("COMMON_429_001", parse(correctWhileLocked.body()).path("code").asText());
    }

    @Test
    void successfulLoginClearsFailureCounter() throws Exception {
        createUser(USER_ID, PHONE, "限流测试用户", null);
        for (int attempt = 1; attempt <= 4; attempt++) {
            HttpResponse<String> wrong = postJson("/api/v1/auth/login",
                    "{\"phone\":\"" + PHONE + "\",\"password\":\"WrongPass@1\"}", null);
            assertEquals(401, wrong.statusCode(), wrong.body());
        }
        assertEquals("4", stringRedisTemplate.opsForValue().get(FAIL_PREFIX + PHONE));

        HttpResponse<String> ok = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + PHONE + "\",\"password\":\"" + RAW_PASSWORD + "\"}", null);
        assertEquals(200, ok.statusCode(), ok.body());
        assertFalse(Boolean.TRUE.equals(stringRedisTemplate.hasKey(FAIL_PREFIX + PHONE)),
                "登录成功应清零失败计数");

        // 清零后重新计数，不会直接触发锁定
        HttpResponse<String> afterResetWrong = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + PHONE + "\",\"password\":\"WrongPass@1\"}", null);
        assertEquals(401, afterResetWrong.statusCode(), afterResetWrong.body());
        assertEquals("1", stringRedisTemplate.opsForValue().get(FAIL_PREFIX + PHONE));
    }
}
