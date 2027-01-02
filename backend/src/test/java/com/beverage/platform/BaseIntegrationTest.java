package com.beverage.platform;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.json.JsonMapper;

/**
 * 集成测试基类：真实 Tomcat 随机端口 + 真实 Docker MySQL 8.4（mysql-test:3307）+ 真实 Redis 7（db15）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class BaseIntegrationTest {

    protected static final HttpClient HTTP = HttpClient.newHttpClient();

    /** 拥有 auth:smoke 权限的测试用户 */
    protected static final long USER_WITH_PERM_ID = 9001L;
    protected static final String USER_WITH_PERM_PHONE = "13800009001";
    /** 无任何权限的测试用户 */
    protected static final long USER_NO_PERM_ID = 9002L;
    protected static final String USER_NO_PERM_PHONE = "13800009002";
    protected static final String RAW_PASSWORD = "Test@123456";

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected StringRedisTemplate stringRedisTemplate;

    @Autowired
    protected JsonMapper jsonMapper;

    /** 支付协议测试配置：内存动态 RSA 密钥 + WireMock 基址（所有集成测试共享同一上下文与端口） */
    @DynamicPropertySource
    static void paymentProperties(DynamicPropertyRegistry registry) {
        PaymentTestEnvironment.register(registry);
        // 巡检告警 Webhook 在测试上下文统一指向共享 WireMock 桩路径（不影响生产默认空配置）
        registry.add("ops.alert.webhook-url",
                () -> PaymentTestEnvironment.wireMockBaseUrl() + "/ops-reconcile-webhook");
    }

    @BeforeEach
    void seedAuthFixtures() {
        String hash = new BCryptPasswordEncoder().encode(RAW_PASSWORD);
        // 清理仅限本测试使用的固定 ID 数据，保证可重复运行
        jdbcTemplate.update("DELETE FROM sys_role_permission WHERE id IN (9001)");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE id IN (9001, 9002)");
        jdbcTemplate.update("DELETE FROM sys_permission WHERE id IN (9001)");
        jdbcTemplate.update("DELETE FROM sys_role WHERE id IN (9001)");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id IN (9001, 9002)");

        jdbcTemplate.update("""
                INSERT INTO sys_user (id, phone, password_hash, nickname, user_type, status)
                VALUES (?, ?, ?, ?, 'INTERNAL', 'ENABLED')
                """, USER_WITH_PERM_ID, USER_WITH_PERM_PHONE, hash, "冒烟-有权限用户");
        jdbcTemplate.update("""
                INSERT INTO sys_user (id, phone, password_hash, nickname, user_type, status)
                VALUES (?, ?, ?, ?, 'INTERNAL', 'ENABLED')
                """, USER_NO_PERM_ID, USER_NO_PERM_PHONE, hash, "冒烟-无权限用户");

        jdbcTemplate.update("INSERT INTO sys_role (id, code, name, sort, status) VALUES (9001, 'SMOKE_TEST_ROLE', '冒烟测试角色', 99, 1)");
        jdbcTemplate.update("INSERT INTO sys_permission (id, parent_id, code, name, type, status) VALUES (9001, 0, 'auth:smoke', '冒烟接口权限', 'API', 1)");
        jdbcTemplate.update("INSERT INTO sys_user_role (id, user_id, role_id) VALUES (9001, ?, 9001)", USER_WITH_PERM_ID);
        jdbcTemplate.update("INSERT INTO sys_role_permission (id, role_id, permission_id) VALUES (9001, 9001, 9001)");
    }

    protected String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    protected HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).GET();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<String> postJson(String path, String jsonBody, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<String> putJson(String path, String jsonBody, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/json; charset=UTF-8")
                .PUT(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<String> postEmpty(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path)))
                .POST(HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected String loginAndGetToken(String phone) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + phone + "\",\"password\":\"" + RAW_PASSWORD + "\"}", null);
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("登录失败: status=" + resp.statusCode() + " body=" + resp.body());
        }
        JsonNode node = jsonMapper.readTree(resp.body());
        return node.path("data").path("tokenValue").asText();
    }

    protected JsonNode parse(String body) {
        return jsonMapper.readTree(body);
    }
}
