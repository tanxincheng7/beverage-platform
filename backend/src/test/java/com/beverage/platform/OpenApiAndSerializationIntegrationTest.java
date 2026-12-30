package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * 冒烟项 4：/v3/api-docs 返回 HTTP 200；BigDecimal 与 LocalDateTime 按 Jackson 3 全局配置序列化。
 */
class OpenApiAndSerializationIntegrationTest extends BaseIntegrationTest {

    private static final Pattern DATE_TIME = Pattern.compile("\"\\w+\":\"(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2})\"");

    @Test
    void apiDocsReturns200AndContainsSmokeEndpoint() throws Exception {
        HttpResponse<String> resp = get("/v3/api-docs", null);
        assertEquals(200, resp.statusCode(), resp.body());
        String body = resp.body();
        assertTrue(body.contains("\"openapi\""), "应返回 OpenAPI 文档");
        assertTrue(body.contains("/api/v1/auth/smoke"), "文档应包含冒烟接口路径");
        assertTrue(body.contains("/api/v1/auth/login"), "文档应包含登录接口路径");
    }

    @Test
    void bigDecimalAndLocalDateTimeSerializedByGlobalConfig() throws Exception {
        String token = loginAndGetToken(USER_WITH_PERM_PHONE);
        try {
            HttpResponse<String> resp = get("/api/v1/auth/smoke", token);
            assertEquals(200, resp.statusCode(), resp.body());
            String body = resp.body();

            // BigDecimal -> JSON 字符串（toPlainString，两位小数精确保留）
            assertTrue(body.contains("\"sampleAmount\":\"1234.50\""),
                    "BigDecimal 应按全局配置序列化为字符串 \"1234.50\"，实际: " + body);
            assertFalse(body.contains("\"sampleAmount\":1234"),
                    "BigDecimal 不得序列化为数字");

            // LocalDateTime -> "yyyy-MM-dd HH:mm:ss"
            assertTrue(Pattern.compile("\"serverTime\":\"\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\"").matcher(body).find(),
                    "serverTime 应为 yyyy-MM-dd HH:mm:ss，实际: " + body);
            assertTrue(Pattern.compile("\"timestamp\":\"\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\"").matcher(body).find(),
                    "ApiResult.timestamp 应为 yyyy-MM-dd HH:mm:ss，实际: " + body);
            assertFalse(body.contains("T00:") || body.contains("T12:") || body.contains("T13:"),
                    "LocalDateTime 不应输出 ISO 的 T 分隔格式: " + body);
        } finally {
            postEmpty("/api/v1/auth/logout", token);
        }
    }
}
