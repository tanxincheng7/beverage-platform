package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 门店/业务员端受控文件预览 IDOR 测试：上传/归属记录最小绑定；门店 A 可读、门店 B 403；
 * 未登录 401；路径穿越 400；未命中归属统一 403 防枚举；响应头 nosniff/no-store/inline。
 */
class ScopedFilePreviewIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long OWNER_A = 9161L;
    private static final String OWNER_A_PHONE = "13900009161";
    private static final long STAFF_A_ENABLED = 9162L;
    private static final String STAFF_A_ENABLED_PHONE = "13900009162";
    private static final long STAFF_A_DISABLED = 9163L;
    private static final String STAFF_A_DISABLED_PHONE = "13900009163";
    private static final long OWNER_B = 9164L;
    private static final String OWNER_B_PHONE = "13900009164";
    private static final long SALESMAN_A = 9165L;
    private static final String SALESMAN_A_PHONE = "13900009165";
    private static final long SALESMAN_B = 9166L;
    private static final String SALESMAN_B_PHONE = "13900009166";

    private static final long STORE_A = 9261L;
    private static final long STORE_B = 9262L;

    private static final byte[] JPEG = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3};
    private static final byte[] PDF = "%PDF-1.4 preview-test".getBytes(StandardCharsets.UTF_8);

    private final List<String> uploadedKeys = new ArrayList<>();

    @BeforeEach
    void seedPreviewFixture() {
        createUser(OWNER_A, OWNER_A_PHONE, "预览门店A老板", null, "STORE_OWNER");
        createUser(STAFF_A_ENABLED, STAFF_A_ENABLED_PHONE, "预览门店A店员", null, "STORE_STAFF");
        createUser(STAFF_A_DISABLED, STAFF_A_DISABLED_PHONE, "预览门店A禁用店员", null, "STORE_STAFF");
        createUser(OWNER_B, OWNER_B_PHONE, "预览门店B老板", null, "STORE_OWNER");
        createUser(SALESMAN_A, SALESMAN_A_PHONE, "预览业务员A", "330000", "SALESMAN");
        createUser(SALESMAN_B, SALESMAN_B_PHONE, "预览业务员B", "320000", "SALESMAN");
        LocalDateTime now = LocalDateTime.now();
        createStore(STORE_A, "IT-PREVIEW-A", OWNER_A, "APPROVED", "330000", "330100", SALESMAN_A,
                now.minusDays(3), null);
        createStore(STORE_B, "IT-PREVIEW-B", OWNER_B, "APPROVED", "320000", "320100", SALESMAN_B,
                now.minusDays(3), null);
        createMember(9361L, STORE_A, OWNER_A, "OWNER", "ENABLED", 1, "");
        createMember(9362L, STORE_A, STAFF_A_ENABLED, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        createMember(9363L, STORE_A, STAFF_A_DISABLED, "STAFF", "DISABLED", 0, "ORDER_VIEW");
        createMember(9364L, STORE_B, OWNER_B, "OWNER", "ENABLED", 1, "");
    }

    @AfterEach
    void cleanupUploadedObjects() {
        for (String key : uploadedKeys) {
            objectStorage.deleteObject(key);
        }
        uploadedKeys.clear();
    }

    private String uploadKey(String token, String scene) throws Exception {
        HttpResponse<String> resp = postMultipart("/api/v1/files/upload", token,
                Map.of("scene", scene), "file", "evidence.jpg", "image/jpeg", JPEG);
        assertEquals(200, resp.statusCode(), resp.body());
        String key = parse(resp.body()).path("data").path("key").asText();
        uploadedKeys.add(key);
        return key;
    }

    private String putObject(String key, byte[] bytes, String contentType) {
        objectStorage.putObject(key, bytes, contentType);
        uploadedKeys.add(key);
        return key;
    }

    private HttpResponse<byte[]> rawGetKey(String key, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(
                url("/api/v1/files/preview?key=" + URLEncoder.encode(key, StandardCharsets.UTF_8)))).GET();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> rawGetUrl(String pathAndQuery, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(pathAndQuery))).GET();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String bodyText(HttpResponse<byte[]> resp) {
        return new String(resp.body(), StandardCharsets.UTF_8);
    }

    @Test
    void storeCanPreviewOwnUploadsWhileOtherStoreIsForbiddenAndAnonymousIs401() throws Exception {
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String staffAToken = loginAndGetToken(STAFF_A_ENABLED_PHONE);
        String staffDisabledToken = loginAndGetToken(STAFF_A_DISABLED_PHONE);
        String ownerBToken = loginAndGetToken(OWNER_B_PHONE);

        // 门店 A 通过真实上传接口生成 store/payment/return/delivery key
        String storeKey = uploadKey(ownerAToken, "STORE_CERT");
        String paymentKey = uploadKey(ownerAToken, "PAYMENT_PROOF");
        String returnKey = uploadKey(ownerAToken, "RETURN_DAMAGE");
        String returnItemKey = uploadKey(ownerAToken, "RETURN_DAMAGE");
        String deliveryKey = uploadKey(ownerAToken, "DELIVERY_PROOF");

        jdbcTemplate.update("UPDATE biz_store SET storefront_url = ?, license_url = ? WHERE id = ?",
                storeKey, storeKey, STORE_A);
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, channel, amount, status,
                     offline_verify_status, receipt_urls, idempotent_key)
                VALUES (9851, 'PAY-PREVIEW-1', 9990, 'ORD-PREVIEW-1', ?, 'OFFLINE_TRANSFER', 10.00, 'SUCCESS',
                        'VERIFIED', JSON_ARRAY(?), 'test:preview:pay:9851')
                """, STORE_A, paymentKey);
        jdbcTemplate.update("""
                INSERT INTO biz_return_order
                    (id, return_no, order_id, store_id, user_id, return_type, status, evidence_images,
                     is_whole_order, version, deleted)
                VALUES (9871, 'RET-PREVIEW-1', 9990, ?, ?, 'DAMAGE_REFUND', 'PENDING', JSON_ARRAY(?), 0, 0, 0)
                """, STORE_A, OWNER_A, returnKey);
        jdbcTemplate.update("""
                INSERT INTO biz_return_item
                    (id, return_id, order_item_id, sku_id, item_type, qty, unit_price, refund_amount, image_urls)
                VALUES (9872, 9871, 9981, 8511, 'NORMAL', 1, 0.00, 0.00, JSON_ARRAY(?))
                """, returnItemKey);
        // 签收单（delivery/）：绑定到门店 A 的订单 delivery_proof_url
        jdbcTemplate.update("""
                INSERT INTO biz_order
                    (id, order_no, source, store_id, store_name, user_id, status, settlement_type, pay_channel,
                     goods_amount, freight_amount, total_amount, paid_amount, refunded_amount, version, deleted,
                     delivery_proof_url)
                VALUES (9852, 'ORD-PREVIEW-DELIVERY', 'SELF', ?, 'IT-PREVIEW-A', ?, 'RECEIVED', 'CASH',
                        'OFFLINE_TRANSFER', 10.00, 0.00, 10.00, 10.00, 0.00, 0, 0, ?)
                """, STORE_A, OWNER_A, deliveryKey);

        // invoice/ 无移动端上传场景：直接落对象并由业务记录绑定到门店 A
        String invoiceKey = putObject("invoice/9261/preview-test.pdf", PDF, "application/pdf");
        jdbcTemplate.update("""
                INSERT INTO biz_invoice_request
                    (id, request_no, user_id, store_id, title_id, order_ids, total_amount, invoice_type,
                     status, invoice_pdf_url, idempotent_key)
                VALUES (9881, 'INV-PREVIEW-1', ?, ?, 1, JSON_ARRAY(9990), 10.00, 'NORMAL', 'ISSUED', ?,
                        'test:preview:invoice:9881')
                """, OWNER_A, STORE_A, invoiceKey);

        // 门店 A OWNER 可读自己门店的 store/payment/return/invoice 文件，响应头符合安全要求
        HttpResponse<byte[]> storeResp = rawGetKey(storeKey, ownerAToken);
        assertEquals(200, storeResp.statusCode(), bodyText(storeResp));
        assertArrayEquals(JPEG, storeResp.body());
        assertEquals("image/jpeg", storeResp.headers().firstValue("Content-Type").orElse(""));
        assertEquals("nosniff", storeResp.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(storeResp.headers().firstValue("Content-Disposition").orElse("").startsWith("inline"));
        assertTrue(storeResp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));

        for (String key : List.of(paymentKey, returnKey, returnItemKey)) {
            HttpResponse<byte[]> resp = rawGetKey(key, ownerAToken);
            assertEquals(200, resp.statusCode(), "门店 A 应可读 " + key + " body=" + bodyText(resp));
            assertArrayEquals(JPEG, resp.body());
            assertEquals("nosniff", resp.headers().firstValue("X-Content-Type-Options").orElse(""));
            assertTrue(resp.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        }
        HttpResponse<byte[]> deliveryResp = rawGetKey(deliveryKey, ownerAToken);
        assertEquals(200, deliveryResp.statusCode(), bodyText(deliveryResp));
        assertArrayEquals(JPEG, deliveryResp.body());
        assertEquals("nosniff", deliveryResp.headers().firstValue("X-Content-Type-Options").orElse(""));

        HttpResponse<byte[]> invoiceResp = rawGetKey(invoiceKey, ownerAToken);
        assertEquals(200, invoiceResp.statusCode(), bodyText(invoiceResp));
        assertArrayEquals(PDF, invoiceResp.body());
        assertEquals("application/pdf", invoiceResp.headers().firstValue("Content-Type").orElse(""));
        assertTrue(invoiceResp.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment"));
        assertEquals("nosniff", invoiceResp.headers().firstValue("X-Content-Type-Options").orElse(""));

        // 启用成员可读；禁用成员 403
        assertEquals(200, rawGetKey(paymentKey, staffAToken).statusCode());
        HttpResponse<byte[]> disabledResp = rawGetKey(paymentKey, staffDisabledToken);
        assertEquals(403, disabledResp.statusCode(), bodyText(disabledResp));
        assertTrue(bodyText(disabledResp).contains("AUTH_403_001"));

        // 门店 B 读取门店 A 的 store/payment/return/invoice 文件一律 403 AUTH_403_001
        for (String key : List.of(storeKey, paymentKey, returnKey, returnItemKey, invoiceKey, deliveryKey)) {
            HttpResponse<byte[]> denied = rawGetKey(key, ownerBToken);
            assertEquals(403, denied.statusCode(), "跨门店必须 403: " + key + " body=" + bodyText(denied));
            assertTrue(bodyText(denied).contains("AUTH_403_001"));
        }

        // 未登录 401 AUTH_401_001
        HttpResponse<byte[]> anon = rawGetKey(storeKey, null);
        assertEquals(401, anon.statusCode(), bodyText(anon));
        assertTrue(bodyText(anon).contains("AUTH_401_001"));

        // ../ 路径穿越与非法前缀 400 COMMON_400_001
        for (String bad : List.of("../application.yml", "store/../application.yml", "store/./a.jpg",
                "config/application.yml", "store/a.html")) {
            HttpResponse<byte[]> resp = rawGetKey(bad, ownerAToken);
            assertEquals(400, resp.statusCode(), "非法 key 必须 400: " + bad + " body=" + bodyText(resp));
            assertTrue(bodyText(resp).contains("COMMON_400_001"));
        }
        assertEquals(400, rawGetUrl("/api/v1/files/preview?key=store/%2e%2e/application.yml", ownerAToken)
                .statusCode());
        assertEquals(400, rawGetUrl("/api/v1/files/preview", ownerAToken).statusCode());

        // 合法前缀但未命中任何归属记录：统一 403，不暴露 404 枚举差异
        HttpResponse<byte[]> unmatched = rawGetKey("payment/20260101/not-exists.jpg", ownerAToken);
        assertEquals(403, unmatched.statusCode(), bodyText(unmatched));
        assertTrue(bodyText(unmatched).contains("AUTH_403_001"));
        HttpResponse<byte[]> deliveryUnmatched = rawGetKey("delivery/20260101/not-exists.jpg", ownerAToken);
        assertEquals(403, deliveryUnmatched.statusCode(), bodyText(deliveryUnmatched));
        assertTrue(bodyText(deliveryUnmatched).contains("AUTH_403_001"));
    }

    @Test
    void visitPhotoOnlyReadableByOwningSalesman() throws Exception {
        String salesmanAToken = loginAndGetToken(SALESMAN_A_PHONE);
        String salesmanBToken = loginAndGetToken(SALESMAN_B_PHONE);
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String key = putObject("sfa/visits/9165/9261/2027-01-02/preview/uuid/watermarked.jpg", JPEG, "image/jpeg");
        jdbcTemplate.update("""
                INSERT INTO biz_visit_log
                    (id, salesman_id, store_id, punch_time, lng, lat, coordinate_system, coordinate_source,
                     status, photo_url, watermarked_at, degraded_flag, idempotent_key, create_time, update_time)
                VALUES (9891, ?, ?, NOW(), 121.550000, 29.880000, 'gcj02', 'GPS', 'NORMAL', ?, NOW(), 0,
                        'test:preview:visit:9891', NOW(), NOW())
                """, SALESMAN_A, STORE_A, key);

        HttpResponse<byte[]> own = rawGetKey(key, salesmanAToken);
        assertEquals(200, own.statusCode(), bodyText(own));
        assertArrayEquals(JPEG, own.body());
        assertEquals("nosniff", own.headers().firstValue("X-Content-Type-Options").orElse(""));

        HttpResponse<byte[]> otherSalesman = rawGetKey(key, salesmanBToken);
        assertEquals(403, otherSalesman.statusCode(), bodyText(otherSalesman));
        assertTrue(bodyText(otherSalesman).contains("AUTH_403_001"));

        HttpResponse<byte[]> storeOwner = rawGetKey(key, ownerAToken);
        assertEquals(403, storeOwner.statusCode(), bodyText(storeOwner));
        assertTrue(bodyText(storeOwner).contains("AUTH_403_001"));
    }
}
