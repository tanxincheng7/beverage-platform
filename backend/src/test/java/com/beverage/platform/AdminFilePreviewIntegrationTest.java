package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.ObjectStorageSpi;

/**
 * 安全文件预览接口集成测试：前缀/扩展名白名单、路径穿越、角色鉴权、响应头与 inline/attachment 策略。
 */
class AdminFilePreviewIntegrationTest extends CustomerIntegrationTestSupport {

    private static final long ADMIN_ID = 9170L;
    private static final String ADMIN_PHONE = "13900009170";
    private static final long STORE_OWNER_ID = 9171L;
    private static final String STORE_OWNER_PHONE = "13900009171";
    private static final long FINANCE_ID = 9172L;
    private static final String FINANCE_PHONE = "13900009172";

    @Autowired
    private ObjectStorageSpi objectStorage;

    private final List<String> uploadedKeys = new ArrayList<>();

    @AfterEach
    void cleanupUploadedObjects() {
        for (String key : uploadedKeys) {
            objectStorage.deleteObject(key);
        }
        uploadedKeys.clear();
    }

    private void upload(String key, String contentType, byte[] bytes) {
        objectStorage.putObject(key, bytes, contentType);
        uploadedKeys.add(key);
        assertNotNull(key);
    }

    private HttpResponse<byte[]> rawGet(String query, String token) throws Exception {
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest.newBuilder(
                java.net.URI.create(url("/api/v1/admin/files/preview?" + query))).GET();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String encodeKey(String key) {
        return "key=" + URLEncoder.encode(key, StandardCharsets.UTF_8);
    }

    @Test
    void previewsWhitelistedImageInlineAndPdfAsAttachmentWithNosniff() throws Exception {
        createUser(ADMIN_ID, ADMIN_PHONE, "预览管理员", null, "SUPER_ADMIN");
        createUser(FINANCE_ID, FINANCE_PHONE, "预览财务", null, "FINANCE");
        createUser(STORE_OWNER_ID, STORE_OWNER_PHONE, "预览门店", null, "STORE_OWNER");
        String imageKey = "store/9170/storefront.JPG";
        String visitKey = "sfa/visits/9160/9301/2027-01-02/uuid-1/watermarked.jpg";
        String pdfKey = "invoice/9701/abc-2.pdf";
        byte[] imageBytes = new byte[] {1, 2, 3, 4};
        byte[] visitBytes = new byte[] {5, 6, 7};
        byte[] pdfBytes = new byte[] {'%', 'P', 'D', 'F', '-', '1'};
        upload(imageKey, "image/jpeg", imageBytes);
        upload(visitKey, "image/jpeg", visitBytes);
        upload(pdfKey, "application/pdf", pdfBytes);

        String adminToken = loginAndGetToken(ADMIN_PHONE);
        HttpResponse<byte[]> imageResp = rawGet(encodeKey(imageKey), adminToken);
        assertEquals(200, imageResp.statusCode(), new String(imageResp.body(), StandardCharsets.UTF_8));
        assertArrayEquals(imageBytes, imageResp.body());
        assertEquals("image/jpeg", imageResp.headers().firstValue("Content-Type").orElse(""));
        assertEquals("nosniff", imageResp.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(imageResp.headers().firstValue("Content-Disposition").orElse("").startsWith("inline"),
                "图片必须 inline 展示");
        assertTrue(imageResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));

        HttpResponse<byte[]> visitResp = rawGet(encodeKey(visitKey), adminToken);
        assertEquals(200, visitResp.statusCode());
        assertArrayEquals(visitBytes, visitResp.body());
        assertEquals("nosniff", visitResp.headers().firstValue("X-Content-Type-Options").orElse(""));

        HttpResponse<byte[]> pdfResp = rawGet(encodeKey(pdfKey), loginAndGetToken(FINANCE_PHONE));
        assertEquals(200, pdfResp.statusCode());
        assertArrayEquals(pdfBytes, pdfResp.body());
        assertEquals("application/pdf", pdfResp.headers().firstValue("Content-Type").orElse(""));
        assertEquals("nosniff", pdfResp.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(pdfResp.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment"),
                "PDF 必须 attachment 下载，禁止浏览器直接内嵌渲染");

        // 普通门店账号 403、未登录 401
        HttpResponse<byte[]> storeResp = rawGet(encodeKey(imageKey), loginAndGetToken(STORE_OWNER_PHONE));
        assertEquals(403, storeResp.statusCode(), new String(storeResp.body(), StandardCharsets.UTF_8));
        assertTrue(new String(storeResp.body(), StandardCharsets.UTF_8).contains("AUTH_403_001"));
        HttpResponse<byte[]> anonResp = rawGet(encodeKey(imageKey), null);
        assertEquals(401, anonResp.statusCode());
        assertTrue(new String(anonResp.body(), StandardCharsets.UTF_8).contains("AUTH_401_001"));

        // 合法 key 但对象不存在 → 404
        HttpResponse<byte[]> missingResp = rawGet(encodeKey("store/9170/missing.jpg"), adminToken);
        assertEquals(404, missingResp.statusCode());
    }

    @Test
    void enforcesPrefixRoleMatrixForPreview() throws Exception {
        long[][] users = {
                {9173L, 0}, {9174L, 1}, {9175L, 2}, {9176L, 3}, {9177L, 4}, {9178L, 5}
        };
        String[] roleCodes = {"SUPER_ADMIN", "ADMIN", "FINANCE", "WAREHOUSE", "SALES_MANAGER", "STORE_OWNER"};
        Map<String, String> tokens = new LinkedHashMap<>();
        for (long[] user : users) {
            long id = user[0];
            String role = roleCodes[(int) user[1]];
            String phone = "13900009" + String.format("%03d", id % 1000);
            createUser(id, phone, "矩阵-" + role, null, role);
            tokens.put(role, loginAndGetToken(phone));
        }

        byte[] jpg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1};
        byte[] pdf = new byte[] {'%', 'P', 'D', 'F'};
        String invoiceKey = "invoice/9701/matrix.pdf";
        String paymentKey = "payment/9701/matrix.jpg";
        String visitKey = "sfa/visits/9160/9301/2027-01-02/matrix/watermarked.jpg";
        String storeKey = "store/9701/matrix.jpg";
        String returnKey = "return/9701/matrix.jpg";
        String deliveryKey = "delivery/9701/matrix.jpg";
        upload(invoiceKey, "application/pdf", pdf);
        upload(paymentKey, "image/jpeg", jpg);
        upload(visitKey, "image/jpeg", jpg);
        upload(storeKey, "image/jpeg", jpg);
        upload(returnKey, "image/jpeg", jpg);
        upload(deliveryKey, "image/jpeg", jpg);

        Map<String, Set<String>> requiredRoles = Map.of(
                invoiceKey, Set.of("SUPER_ADMIN", "ADMIN", "FINANCE"),
                paymentKey, Set.of("SUPER_ADMIN", "ADMIN", "FINANCE"),
                visitKey, Set.of("SUPER_ADMIN", "ADMIN", "SALES_MANAGER"),
                storeKey, Set.of("SUPER_ADMIN", "ADMIN", "SALES_MANAGER", "FINANCE"),
                returnKey, Set.of("SUPER_ADMIN", "ADMIN", "WAREHOUSE", "FINANCE"),
                deliveryKey, Set.of("SUPER_ADMIN", "ADMIN", "WAREHOUSE", "FINANCE"));

        for (Map.Entry<String, Set<String>> entry : requiredRoles.entrySet()) {
            for (Map.Entry<String, String> tokenEntry : tokens.entrySet()) {
                String role = tokenEntry.getKey();
                HttpResponse<byte[]> resp = rawGet(encodeKey(entry.getKey()), tokenEntry.getValue());
                int expected = entry.getValue().contains(role) ? 200 : 403;
                assertEquals(expected, resp.statusCode(),
                        "角色 " + role + " 访问 " + entry.getKey() + " 应返回 " + expected + "，实际 "
                                + resp.statusCode() + " body=" + new String(resp.body(), StandardCharsets.UTF_8));
                if (expected == 403) {
                    assertTrue(new String(resp.body(), StandardCharsets.UTF_8).contains("AUTH_403_001"));
                }
            }
        }
    }

    @Test
    void rejectsPathTraversalAbsolutePathsAndNonWhitelistedPrefixOrExtension() throws Exception {
        createUser(ADMIN_ID, ADMIN_PHONE, "预览管理员", null, "SUPER_ADMIN");
        String token = loginAndGetToken(ADMIN_PHONE);

        List<String> badKeys = List.of(
                "../application.yml",
                "../../etc/passwd",
                "sfa/visits/../../application.yml",
                "store/../application.yml",
                "store/./a.jpg",
                "store//a.jpg",
                "/etc/passwd.jpg",
                "/tmp/evil.jpg",
                "C:/Windows/win.jpg",
                "store\\..\\application.yml",
                "application.yml",
                "config/application.yml",
                "sfa/other/a.jpg",
                "store/a.html",
                "store/a.svg",
                "invoice/a.xml",
                "payment/a.yml",
                "payment/a.exe",
                "store/a.jpg.exe",
                "store/no-extension",
                "store/.jpg",
                "store/a.jpg%00.png",
                "store/a..b.jpg");
        for (String key : badKeys) {
            HttpResponse<byte[]> resp = rawGet(encodeKey(key), token);
            assertEquals(400, resp.statusCode(), "非法 key 必须 400: " + key);
            assertTrue(new String(resp.body(), StandardCharsets.UTF_8).contains("COMMON_400_001"),
                    "应返回统一参数校验错误: " + key);
        }

        // 原始 URL 中的 %2e%2e 被容器解码为 .. 后仍须拒绝
        HttpResponse<byte[]> encoded = rawGet("key=store/%2e%2e/application.yml", token);
        assertEquals(400, encoded.statusCode());

        // 缺少 key 参数 → 400
        HttpResponse<byte[]> noKey = rawGet("", token);
        assertEquals(400, noKey.statusCode());
    }
}
