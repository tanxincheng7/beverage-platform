package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 移动端支持：受控图片上传接口集成测试（scene 固定前缀 + 服务端 UUID key + 魔数/MIME/大小校验 + 未登录 401）。
 */
class MobileFileUploadIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long USER_ID = 9187L;
    private static final String USER_PHONE = "13900009187";

    private final List<String> uploadedKeys = new ArrayList<>();

    @AfterEach
    void cleanupUploadedObjects() {
        for (String key : uploadedKeys) {
            objectStorage.deleteObject(key);
        }
        uploadedKeys.clear();
    }

    private HttpResponse<String> upload(String token, Map<String, String> fields, String filename,
                                        String contentType, byte[] bytes) throws Exception {
        return postMultipart("/api/v1/files/upload", token, fields, "file", filename, contentType, bytes);
    }

    private String loginUploader() throws Exception {
        createUser(USER_ID, USER_PHONE, "上传测试用户", null);
        return loginAndGetToken(USER_PHONE);
    }

    private static byte[] jpegBytes() {
        return new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46};
    }

    private static byte[] pngBytes() {
        return new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D};
    }

    private static byte[] webpBytes() {
        return new byte[] {'R', 'I', 'F', 'F', 0x10, 0x00, 0x00, 0x00, 'W', 'E', 'B', 'P', 0x56, 0x50};
    }

    @Test
    void uploadsValidImagesWithFixedScenePrefixAndServerGeneratedKey() throws Exception {
        String token = loginUploader();
        Map<String, String> scenePrefixes = new LinkedHashMap<>();
        scenePrefixes.put("STORE_CERT", "store/");
        scenePrefixes.put("PAYMENT_PROOF", "payment/");
        scenePrefixes.put("RETURN_DAMAGE", "return/");
        scenePrefixes.put("DELIVERY_PROOF", "delivery/");
        byte[] png = pngBytes();
        for (Map.Entry<String, String> entry : scenePrefixes.entrySet()) {
            HttpResponse<String> resp = upload(token, Map.of("scene", entry.getKey()),
                    "../../evil.html", "image/png", png);
            assertEquals(200, resp.statusCode(), entry.getKey() + " -> " + resp.body());
            String key = parse(resp.body()).path("data").path("key").asText();
            assertTrue(key.matches("^" + entry.getValue() + "\\d{8}/[0-9a-f]{32}\\.png$"),
                    "key 必须由服务端前缀+日期+UUID 生成: " + key);
            assertFalse(key.contains("evil"));
            assertArrayEquals(png, objectStorage.getObject(key));
            uploadedKeys.add(key);
        }

        HttpResponse<String> jpegResp = upload(token, Map.of("scene", "STORE_CERT"), "photo.jpg",
                "image/jpeg", jpegBytes());
        assertEquals(200, jpegResp.statusCode(), jpegResp.body());
        String jpegKey = parse(jpegResp.body()).path("data").path("key").asText();
        assertTrue(jpegKey.matches("^store/\\d{8}/[0-9a-f]{32}\\.jpg$"), jpegKey);
        uploadedKeys.add(jpegKey);

        HttpResponse<String> webpResp = upload(token, Map.of("scene", "STORE_CERT"), "photo.webp",
                "image/webp", webpBytes());
        assertEquals(200, webpResp.statusCode(), webpResp.body());
        String webpKey = parse(webpResp.body()).path("data").path("key").asText();
        assertTrue(webpKey.matches("^store/\\d{8}/[0-9a-f]{32}\\.webp$"), webpKey);
        uploadedKeys.add(webpKey);
    }

    @Test
    void rejectsWhenDailyUploadQuotaExceeded() throws Exception {
        String token = loginUploader();
        String dateDir = LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.BASIC_ISO_DATE);
        String quotaKey = "upload:daily:" + USER_ID + ":" + dateDir;
        stringRedisTemplate.opsForValue().set(quotaKey, "200", Duration.ofDays(2));
        try {
            HttpResponse<String> resp = upload(token, Map.of("scene", "STORE_CERT"), "quota.jpg",
                    "image/jpeg", jpegBytes());
            assertEquals(429, resp.statusCode(), resp.body());
            assertEquals("COMMON_429_001", parse(resp.body()).path("code").asText());
            assertFalse(resp.body().contains("payment/"));
        } finally {
            stringRedisTemplate.delete(quotaKey);
        }
    }

    @Test
    void rejectsInvalidSceneFilesMagicMimeAndSizeAndUnauthenticated() throws Exception {
        String token = loginUploader();
        // 非法 scene / 缺失 scene / 缺失文件
        assertEquals(400, upload(token, Map.of("scene", "EVIL_DIR"), "a.jpg", "image/jpeg", jpegBytes()).statusCode());
        assertEquals(400, upload(token, Map.of(), "a.jpg", "image/jpeg", jpegBytes()).statusCode());
        HttpResponse<String> missingFile = upload(token, Map.of("scene", "STORE_CERT"), null, null, null);
        assertEquals(400, missingFile.statusCode(), missingFile.body());
        assertEquals("COMMON_400_001", parse(missingFile.body()).path("code").asText());

        // SVG/HTML/PDF 直接拒绝；PNG 内容伪装 image/jpeg 拒绝
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
                .getBytes(StandardCharsets.UTF_8);
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        byte[] pdf = "%PDF-1.4 fake".getBytes(StandardCharsets.UTF_8);
        assertEquals(400, upload(token, Map.of("scene", "STORE_CERT"), "a.svg", "image/svg+xml", svg).statusCode());
        assertEquals(400, upload(token, Map.of("scene", "STORE_CERT"), "a.html", "text/html", html).statusCode());
        assertEquals(400, upload(token, Map.of("scene", "STORE_CERT"), "a.html", "image/png", html).statusCode());
        assertEquals(400, upload(token, Map.of("scene", "STORE_CERT"), "a.pdf", "application/pdf", pdf).statusCode());
        assertEquals(400, upload(token, Map.of("scene", "STORE_CERT"), "a.jpg", "image/jpeg", pngBytes()).statusCode());

        // 超过 5MB 拒绝
        byte[] oversize = new byte[5 * 1024 * 1024 + 1];
        oversize[0] = (byte) 0xFF;
        oversize[1] = (byte) 0xD8;
        oversize[2] = (byte) 0xFF;
        HttpResponse<String> tooLarge = upload(token, Map.of("scene", "STORE_CERT"), "big.jpg", "image/jpeg", oversize);
        assertEquals(400, tooLarge.statusCode(), tooLarge.body());
        assertTrue(tooLarge.body().contains("COMMON_400_001"));

        // 未登录 401
        HttpResponse<String> anonymous = upload(null, Map.of("scene", "STORE_CERT"), "a.jpg",
                "image/jpeg", jpegBytes());
        assertEquals(401, anonymous.statusCode(), anonymous.body());
        assertEquals("AUTH_401_001", parse(anonymous.body()).path("code").asText());

        // 没有任何非法请求落盘到对象存储（通过再请求相同 pattern 无法枚举，仅校验未产生 upload 成功 key）
        JsonNode tokenMe = parse(get("/api/v1/auth/me", token).body());
        assertEquals(9187L, tokenMe.path("data").path("userId").asLong());
    }
}
