package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 冒烟项 5：/actuator/health 返回 UP，MySQL 与 Redis 组件均为 UP。
 */
class HealthCheckIntegrationTest extends BaseIntegrationTest {

    @Test
    void healthEndpointReportsUpForMysqlAndRedis() throws Exception {
        HttpResponse<String> resp = get("/actuator/health", null);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode body = parse(resp.body());
        String raw = resp.body();

        assertEquals("UP", body.path("status").asText(), raw);
        JsonNode components = body.path("components");
        assertEquals("UP", components.path("db").path("status").asText(), "MySQL(db) 组件应为 UP: " + raw);
        assertEquals("UP", components.path("redis").path("status").asText(), "Redis 组件应为 UP: " + raw);
    }
}
