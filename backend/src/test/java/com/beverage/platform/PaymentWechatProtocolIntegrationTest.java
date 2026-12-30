package com.beverage.platform;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.payment.wechat.WechatPayV3Gateway;
import com.beverage.platform.payment.wechat.WechatPlatformCertificate;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2：微信支付 APIv3 真协议 WireMock 测试（绝不绕过加解密/签名）：
 * JSAPI/App 下单商户签名、应答平台验签、篡改签名/300s 防重放、/v3/certificates 空 AAD 解密、
 * 真加密支付回调入账、5 线程并发重复回调幂等、差 1 分金额拒绝、丢失回调主动查单补单。
 */
class PaymentWechatProtocolIntegrationTest extends PaymentIntegrationTestSupport {

    @Autowired
    private WechatPayV3Gateway wechatPayV3Gateway;
    @Autowired
    private PaymentCompensationService compensationService;

    @Test
    void wechatJsapiAndAppCreatePaySignRequestsAndReturnVerifiablePayParams() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");

        // JSAPI
        long jsapiOrderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx201410272009395522657a690389285100");
        JsonNode jsapi = createWechatPayment(ownerToken, jsapiOrderId, "WECHAT_JSAPI");
        assertEquals("WECHAT_JSAPI", jsapi.path("channel").asText());
        assertEquals("20.00", jsapi.path("amount").asText());
        assertEquals("PAYING", jsapi.path("status").asText());
        assertEquals("wx201410272009395522657a690389285100", jsapi.path("prepayId").asText());
        JsonNode jsapiParams = jsapi.path("payParams");
        assertEquals(PaymentTestEnvironment.APP_ID, jsapiParams.path("appId").asText());
        assertEquals("RSA", jsapiParams.path("signType").asText());
        assertEquals("prepay_id=wx201410272009395522657a690389285100", jsapiParams.path("package").asText());
        String jsapiSignMessage = jsapiParams.path("appId").asText() + "\n" + jsapiParams.path("timeStamp").asText()
                + "\n" + jsapiParams.path("nonceStr").asText() + "\n" + jsapiParams.path("package").asText() + "\n";
        assertTrue(PaymentTestEnvironment.rsaVerify(PaymentTestEnvironment.MERCHANT_KEY_PAIR.getPublic(),
                jsapiSignMessage, jsapiParams.path("paySign").asText()), "JSAPI paySign 应为合法商户签名");
        // 商户请求 Authorization 已由 WireMock 桩强制校验（签名不符不会命中 200 桩）
        List<com.github.tomakehurst.wiremock.verification.LoggedRequest> jsapiRequests =
                PaymentTestEnvironment.wireMock().findAll(postRequestedFor(urlPathEqualTo("/v3/pay/transactions/jsapi")));
        assertEquals(1, jsapiRequests.size());
        JsonNode jsapiReqBody = parse(jsapiRequests.get(0).getBodyAsString());
        assertEquals(2000, jsapiReqBody.path("amount").path("total").asInt());
        assertEquals(jsapi.path("paymentNo").asText(), jsapiReqBody.path("out_trade_no").asText());
        assertEquals(PaymentTestEnvironment.APP_ID, jsapiReqBody.path("appid").asText());
        assertEquals(PaymentTestEnvironment.MCHID, jsapiReqBody.path("mchid").asText());
        assertEquals("o_test_openid", jsapiReqBody.path("payer").path("openid").asText());

        // APP
        long appOrderId = createStoreOrder(ownerToken, 1, "WECHAT_APP");
        stubWechatPayCreate("WECHAT_APP", "wx_app_prepay_0001");
        JsonNode app = createWechatPayment(ownerToken, appOrderId, "WECHAT_APP");
        assertEquals("10.00", app.path("amount").asText());
        JsonNode appParams = app.path("payParams");
        assertEquals(PaymentTestEnvironment.APP_APP_ID, appParams.path("appid").asText());
        assertEquals(PaymentTestEnvironment.MCHID, appParams.path("partnerid").asText());
        assertEquals("wx_app_prepay_0001", appParams.path("prepayid").asText());
        assertEquals("Sign=WXPay", appParams.path("package").asText());
        String appSignMessage = appParams.path("appid").asText() + "\n" + appParams.path("timestamp").asText()
                + "\n" + appParams.path("noncestr").asText() + "\n" + appParams.path("prepayid").asText() + "\n";
        assertTrue(PaymentTestEnvironment.rsaVerify(PaymentTestEnvironment.MERCHANT_KEY_PAIR.getPublic(),
                appSignMessage, appParams.path("sign").asText()), "App sign 应为合法商户签名");
        List<com.github.tomakehurst.wiremock.verification.LoggedRequest> appRequests =
                PaymentTestEnvironment.wireMock().findAll(postRequestedFor(urlPathEqualTo("/v3/pay/transactions/app")));
        assertEquals(1, appRequests.size());
        JsonNode appReqBody = parse(appRequests.get(0).getBodyAsString());
        assertEquals(1000, appReqBody.path("amount").path("total").asInt());
        assertEquals(PaymentTestEnvironment.APP_APP_ID, appReqBody.path("appid").asText());
        assertTrue(appReqBody.path("payer").isMissingNode() || appReqBody.path("payer").isNull());

        // 落库：PAYING + prepay_id + 幂等键 pay:{orderNo}:{channel}:{attemptNo}
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_payment_record WHERE order_id = ?", jsapiOrderId);
        assertEquals("PAYING", row.get("status"));
        assertEquals("WECHAT_JSAPI", row.get("channel"));
        assertEquals("ORDER", row.get("biz_type"));
        assertEquals("wx201410272009395522657a690389285100", row.get("prepay_id"));
        assertEquals("pay:" + orderNoOf(jsapiOrderId) + ":WECHAT_JSAPI:1", row.get("idempotent_key"));
    }

    @Test
    void tamperedResponseSignatureAndStaleResponseTimestampAreRejected() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");

        // 篡改应答 Wechatpay-Signature
        long order1 = createStoreOrder(ownerToken, 1, "WECHAT_JSAPI");
        String respBody = "{\"prepay_id\":\"wx_tampered_0001\"}";
        Map<String, String> tampered = new LinkedHashMap<>(PaymentTestEnvironment.wechatResponseHeaders(respBody));
        tampered.put("Wechatpay-Signature", "aW52YWxpZC1zaWduYXR1cmU=");
        PaymentTestEnvironment.stubWechatPostWithHeaders("/v3/pay/transactions/jsapi", 200, respBody, tampered);
        HttpResponse<String> r1 = postCreatePayment(ownerToken, order1, "WECHAT_JSAPI");
        assertEquals(422, r1.statusCode(), r1.body());
        assertEquals("PAY_422_002", parse(r1.body()).path("code").asText());
        assertEquals("FAILED", paymentStatus(paymentIdOf(order1)));
        assertEquals("WAIT_PAY", orderStatus(order1));

        // 超过 300s 的过期应答 Wechatpay-Timestamp（签名正确也拒绝）
        PaymentTestEnvironment.resetWireMock();
        long order2 = createStoreOrder(ownerToken, 1, "WECHAT_JSAPI");
        String staleBody = "{\"prepay_id\":\"wx_stale_0001\"}";
        Map<String, String> staleHeaders = PaymentTestEnvironment.wechatResponseHeaders(staleBody,
                Instant.now().getEpochSecond() - 310);
        PaymentTestEnvironment.stubWechatPostWithHeaders("/v3/pay/transactions/jsapi", 200, staleBody, staleHeaders);
        HttpResponse<String> r2 = postCreatePayment(ownerToken, order2, "WECHAT_JSAPI");
        assertEquals(422, r2.statusCode(), r2.body());
        assertEquals("PAY_422_002", parse(r2.body()).path("code").asText());
        assertEquals("FAILED", paymentStatus(paymentIdOf(order2)));
    }

    @Test
    void certificatesEndpointDecryptsWithEmptyAad() throws Exception {
        String pem = "-----BEGIN CERTIFICATE-----\nFAKE-CERT-CONTENT\n-----END CERTIFICATE-----";
        String nonce = "certnonce12a";
        String cipher = PaymentTestEnvironment.aesGcmEncrypt(nonce, "", pem);
        String body = "{\"data\":[{\"serial_no\":\"" + PaymentTestEnvironment.PLATFORM_SERIAL
                + "\",\"encrypt_certificate\":{\"algorithm\":\"AEAD_AES_256_GCM\",\"nonce\":\"" + nonce
                + "\",\"associated_data\":\"\",\"ciphertext\":\"" + cipher + "\"}}]}";
        PaymentTestEnvironment.stubWechatGet("/v3/certificates", 200, body);
        List<WechatPlatformCertificate> certs = wechatPayV3Gateway.downloadCertificates();
        assertEquals(1, certs.size());
        assertEquals(PaymentTestEnvironment.PLATFORM_SERIAL, certs.get(0).serialNo());
        assertEquals(pem, certs.get(0).certificatePem());
    }

    @Test
    void realEncryptedCallbackMarksOrderPaidAndUpdatesLastOrderAt() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_cb_1");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        long paymentId = pay.path("paymentId").asLong();
        String paymentNo = pay.path("paymentNo").asText();
        assertNull(jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", LocalDateTime.class, STORE));

        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "4200000001", 2000);
        assertEquals(200, ack.statusCode(), ack.body());
        JsonNode ackBody = parse(ack.body());
        assertEquals("SUCCESS", ackBody.path("code").asText());
        assertEquals("成功", ackBody.path("message").asText());

        Map<String, Object> payment = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("SUCCESS", payment.get("status"));
        assertEquals("4200000001", payment.get("transaction_id"));
        assertNotNull(payment.get("notify_time"));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        Map<String, Object> order = jdbcTemplate.queryForMap(
                "SELECT status, paid_amount, pay_time, pay_channel FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", order.get("status"));
        assertEquals("WECHAT_JSAPI", order.get("pay_channel"));
        assertEquals(0, bd("20.00").compareTo((java.math.BigDecimal) order.get("paid_amount")));
        assertNotNull(order.get("pay_time"));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", LocalDateTime.class, STORE));

        Map<String, Object> logRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_notify_log WHERE idempotent_key = ?", "pay:notify:WECHAT_JSAPI:4200000001");
        assertEquals("SUCCESS", logRow.get("status"));
        assertEquals("PAYMENT", logRow.get("biz_type"));
        assertEquals(paymentId, ((Number) logRow.get("biz_id")).longValue());
        assertEquals("WECHAT_JSAPI", logRow.get("channel"));
        String content = String.valueOf(logRow.get("content"));
        assertTrue(content.contains("outNo=" + paymentNo));
        assertFalse(content.contains(PaymentTestEnvironment.API_V3_KEY));
        assertFalse(content.contains("13900009681"));
    }

    @Test
    void tamperedCallbackSignatureAndStaleTimestampAreRejected() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_cb_2");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        String paymentNo = pay.path("paymentNo").asText();
        String resource = PaymentTestEnvironment.wechatPaymentResourceJson(paymentNo, "4200000010", 2000);
        String body = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", resource, "abcdef123456");

        // 篡改回调签名
        Map<String, String> badSigHeaders = new LinkedHashMap<>(
                PaymentTestEnvironment.wechatCallbackHeaders(body, Instant.now().getEpochSecond()));
        badSigHeaders.put("Wechatpay-Signature", "aW52YWxpZC1zaWduYXR1cmU=");
        HttpResponse<String> r1 = postJsonWithHeaders("/api/v1/payments/notify/wechat", body, null, badSigHeaders);
        assertEquals(400, r1.statusCode(), r1.body());
        assertEquals("FAIL", parse(r1.body()).path("code").asText());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("PAYING", paymentStatus(pay.path("paymentId").asLong()));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_notify_log", Integer.class));

        // 超过 300s 的过期 Wechatpay-Timestamp 防重放拒绝
        HttpResponse<String> r2 = postWechatNotify("/api/v1/payments/notify/wechat", body,
                Instant.now().getEpochSecond() - 310);
        assertEquals(400, r2.statusCode(), r2.body());
        assertEquals("FAIL", parse(r2.body()).path("code").asText());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("PAYING", paymentStatus(pay.path("paymentId").asLong()));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_notify_log", Integer.class));

        // 正确签名 + 当前时间戳 → 成功入账
        HttpResponse<String> ok = postWechatNotify("/api/v1/payments/notify/wechat", body);
        assertEquals(200, ok.statusCode(), ok.body());
        assertEquals("SUCCESS", parse(ok.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
    }

    @Test
    void concurrentDuplicateCallbacksAllSucceedButMarkPaidTakesEffectOnce() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_cb_3");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        String paymentNo = pay.path("paymentNo").asText();
        String resource = PaymentTestEnvironment.wechatPaymentResourceJson(paymentNo, "4200000002", 2000);
        String body = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", resource, "abcdef123456");
        Map<String, String> headers = PaymentTestEnvironment.wechatCallbackHeaders(
                body, Instant.now().getEpochSecond());
        // 预热一次合法请求的确定性：5 线程同时投递同一加密回调
        int versionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);

        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return postJsonWithHeaders("/api/v1/payments/notify/wechat", body, null, headers);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                assertEquals(200, resp.statusCode(), resp.body());
                assertEquals("SUCCESS", parse(resp.body()).path("code").asText(), resp.body());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        int versionAfter = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        assertEquals(versionBefore + 1, versionAfter, "markPaid 仅应生效 1 次（version 仅 +1）");
        assertEquals("SUCCESS", paymentStatus(pay.path("paymentId").asLong()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?", Integer.class,
                "pay:notify:WECHAT_JSAPI:4200000002"));
    }

    @Test
    void amountOffByOneCentCallbackIsRejectedAndLaterGenuineCallbackStillSucceeds() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_cb_4");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        String paymentNo = pay.path("paymentNo").asText();

        // 差 1 分：应付 20.00（2000 分），回调 1999 分
        String tamperedResource = PaymentTestEnvironment.wechatPaymentResourceJson(paymentNo, "4200000003", 1999);
        String tamperedBody = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", tamperedResource, "abcdef123456");
        HttpResponse<String> rejected = postWechatNotify("/api/v1/payments/notify/wechat", tamperedBody);
        assertEquals(400, rejected.statusCode(), rejected.body());
        JsonNode rejectedBody = parse(rejected.body());
        assertEquals("FAIL", rejectedBody.path("code").asText());
        assertTrue(rejectedBody.path("message").asText().contains("PAY_409_003"), rejected.body());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("PAYING", paymentStatus(pay.path("paymentId").asLong()));
        assertEquals("FAILED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_JSAPI:4200000003"));

        // 随后真实金额回调仍可正常入账（FAILED 日志允许重置重试）
        HttpResponse<String> genuine = deliverWechatPaidCallback(paymentNo, "4200000003", 2000);
        assertEquals(200, genuine.statusCode(), genuine.body());
        assertEquals("SUCCESS", parse(genuine.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(pay.path("paymentId").asLong()));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_JSAPI:4200000003"));
    }

    @Test
    void lostCallbackCompensatedByActiveQueryAndClosedQueryClosesPayment() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long order1 = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        long order2 = createStoreOrder(ownerToken, 1, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_comp_1");
        JsonNode pay1 = createWechatPayment(ownerToken, order1, "WECHAT_JSAPI");
        JsonNode pay2 = createWechatPayment(ownerToken, order2, "WECHAT_JSAPI");
        long paymentId1 = pay1.path("paymentId").asLong();
        long paymentId2 = pay2.path("paymentId").asLong();
        String paymentNo1 = pay1.path("paymentNo").asText();
        String paymentNo2 = pay2.path("paymentNo").asText();
        int versionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, order1);

        // 仅订单 1 支付单超 3 分钟未收到回调；订单 2 为新鲜 PAYING（不应被补偿）
        jdbcTemplate.update("UPDATE biz_payment_record SET update_time = DATE_SUB(NOW(), INTERVAL 4 MINUTE) WHERE id = ?",
                paymentId1);
        String successBody = "{\"appid\":\"" + PaymentTestEnvironment.APP_ID + "\",\"mchid\":\""
                + PaymentTestEnvironment.MCHID + "\",\"out_trade_no\":\"" + paymentNo1
                + "\",\"transaction_id\":\"4200000099\",\"trade_type\":\"JSAPI\",\"trade_state\":\"SUCCESS\","
                + "\"success_time\":\"2026-12-30T17:00:00+08:00\",\"amount\":{\"total\":2000,\"payer_total\":2000,"
                + "\"currency\":\"CNY\",\"payer_currency\":\"CNY\"}}";
        PaymentTestEnvironment.stubWechatGet("/v3/pay/transactions/out-trade-no/" + paymentNo1, 200, successBody);
        String freshBody = "{\"appid\":\"" + PaymentTestEnvironment.APP_ID + "\",\"mchid\":\""
                + PaymentTestEnvironment.MCHID + "\",\"out_trade_no\":\"" + paymentNo2
                + "\",\"transaction_id\":\"4200000098\",\"trade_state\":\"SUCCESS\",\"amount\":{\"total\":1000}}";
        PaymentTestEnvironment.stubWechatGet("/v3/pay/transactions/out-trade-no/" + paymentNo2, 200, freshBody);

        int handled = compensationService.compensatePendingPayments(LocalDateTime.now());
        assertEquals(1, handled, "仅超期 PAYING 支付单应被主动查单补偿");
        assertEquals("SUCCESS", paymentStatus(paymentId1));
        assertEquals("4200000099", jdbcTemplate.queryForObject(
                "SELECT transaction_id FROM biz_payment_record WHERE id = ?", String.class, paymentId1));
        assertEquals("PAID_WAIT_PICK", orderStatus(order1));
        assertEquals(versionBefore + 1, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, order1));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_JSAPI:4200000099"));
        assertEquals("PAYING", paymentStatus(paymentId2), "未超 3 分钟的新鲜 PAYING 支付单不得被补偿");
        assertEquals("WAIT_PAY", orderStatus(order2));

        // 再次补偿：无待处理项（幂等）
        assertEquals(0, compensationService.compensatePendingPayments(LocalDateTime.now()));
        assertEquals(versionBefore + 1, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, order1));

        // 查单返回 CLOSED：CAS 关闭超期 PAYING 支付单（订单保持 WAIT_PAY 由超时关单处理）
        PaymentTestEnvironment.resetWireMock();
        jdbcTemplate.update("UPDATE biz_payment_record SET update_time = DATE_SUB(NOW(), INTERVAL 4 MINUTE) WHERE id = ?",
                paymentId2);
        String closedBody = "{\"appid\":\"" + PaymentTestEnvironment.APP_ID + "\",\"mchid\":\""
                + PaymentTestEnvironment.MCHID + "\",\"out_trade_no\":\"" + paymentNo2
                + "\",\"trade_state\":\"CLOSED\"}";
        PaymentTestEnvironment.stubWechatGet("/v3/pay/transactions/out-trade-no/" + paymentNo2, 200, closedBody);
        assertEquals(1, compensationService.compensatePendingPayments(LocalDateTime.now()));
        assertEquals("CLOSED", paymentStatus(paymentId2));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT close_time FROM biz_payment_record WHERE id = ?", LocalDateTime.class, paymentId2));
        assertEquals("WAIT_PAY", orderStatus(order2));
    }

    @Test
    void concurrentCreatePaymentReusesSingleActivePayingRecord() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_concurrent_prepay");
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return postCreatePayment(ownerToken, orderId, "WECHAT_JSAPI");
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            java.util.Set<Long> paymentIds = new java.util.HashSet<>();
            java.util.Set<String> paymentNos = new java.util.HashSet<>();
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                assertEquals(200, resp.statusCode(), resp.body());
                JsonNode data = parse(resp.body()).path("data");
                paymentIds.add(data.path("paymentId").asLong());
                paymentNos.add(data.path("paymentNo").asText());
                assertEquals("wx_concurrent_prepay", data.path("prepayId").asText());
            }
            assertEquals(1, paymentIds.size(), "同订单同渠道并发发起支付只允许一个 PAYING 支付单");
            assertEquals(1, paymentNos.size());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals("pay:" + orderNoOf(orderId) + ":WECHAT_JSAPI:1", jdbcTemplate.queryForObject(
                "SELECT idempotent_key FROM biz_payment_record WHERE order_id = ?", String.class, orderId));
    }

    @Test
    void reusedPayingRecordWithPrepayKeepsStatusWhenGatewayFailsAndCallbackStillSucceeds() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_keep_prepay");
        JsonNode first = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        long paymentId = first.path("paymentId").asLong();
        String paymentNo = first.path("paymentNo").asText();

        // 第二次复用既有 PAYING 单（已有 prepay_id），网关应答验签失败：不得把原支付单置 FAILED
        PaymentTestEnvironment.resetWireMock();
        String respBody = "{\"prepay_id\":\"wx_new_should_not_matter\"}";
        Map<String, String> badHeaders = new LinkedHashMap<>(PaymentTestEnvironment.wechatResponseHeaders(respBody));
        badHeaders.put("Wechatpay-Signature", "aW52YWxpZC1zaWduYXR1cmU=");
        PaymentTestEnvironment.stubWechatPostWithHeaders("/v3/pay/transactions/jsapi", 200, respBody, badHeaders);
        HttpResponse<String> second = postCreatePayment(ownerToken, orderId, "WECHAT_JSAPI");
        assertEquals(422, second.statusCode(), second.body());
        assertEquals("PAY_422_002", parse(second.body()).path("code").asText());
        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT status, prepay_id FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("PAYING", payRow.get("status"));
        assertEquals("wx_keep_prepay", payRow.get("prepay_id"));

        // 客户仍使用既有 prepay_id 完成支付 → 回调正常入账
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "4200000077", 2000);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(paymentId));
    }

    @Test
    void concurrentCrossChannelCreatePaymentOnlyOneActivePaymentWins() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_cross_jsapi_prepay");
        stubWechatPayCreate("WECHAT_APP", "wx_cross_app_prepay");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<HttpResponse<String>> jsapi = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return postCreatePayment(ownerToken, orderId, "WECHAT_JSAPI");
            });
            Future<HttpResponse<String>> app = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return postCreatePayment(ownerToken, orderId, "WECHAT_APP");
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            HttpResponse<String> r1 = jsapi.get(30, TimeUnit.SECONDS);
            HttpResponse<String> r2 = app.get(30, TimeUnit.SECONDS);
            int success = (r1.statusCode() == 200 ? 1 : 0) + (r2.statusCode() == 200 ? 1 : 0);
            int conflict = (r1.statusCode() == 409 ? 1 : 0) + (r2.statusCode() == 409 ? 1 : 0);
            assertEquals(1, success, "跨渠道并发发起支付仅允许一方成功: " + r1.body() + " / " + r2.body());
            assertEquals(1, conflict, "另一方必须 409: " + r1.body() + " / " + r2.body());
            HttpResponse<String> loser = r1.statusCode() == 409 ? r1 : r2;
            assertEquals("PAY_409_001", parse(loser.body()).path("code").asText());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, orderId));
    }

    @Test
    void secondSuccessfulPaymentOnPaidOrderIsAutoRefundedWithoutTouchingOrder() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long payment1Id = paymentIdOf(orderId);
        int orderVersionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        // 异常历史态：同一订单另有一笔待支付的 WECHAT_APP 支付单
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990202, 'PAY-DUP-2', ?, ?, 9301, 'ORDER', 'WECHAT_APP', 20.00, 'PAYING', NULL, 'PAY-DUP-2',
                    'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_APP:1");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300888\",\"out_refund_no\":\"PAY-DUP-2:late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T19:50:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");

        String resource = PaymentTestEnvironment.wechatPaymentResourceJson("PAY-DUP-2", "4200000200", 2000);
        String body = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", resource, "abcdef123456");
        HttpResponse<String> ack = postWechatNotify("/api/v1/payments/notify/wechat", body);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_APP:4200000200"));

        // 第二笔：扣款成功事实保留 + 自动原路退回（退款单指向第二笔 payment_id）
        Map<String, Object> pay2 = jdbcTemplate.queryForMap(
                "SELECT status, transaction_id, refunded_amount FROM biz_payment_record WHERE id = 990202");
        assertEquals("REFUNDED", pay2.get("status"));
        assertEquals("4200000200", pay2.get("transaction_id"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) pay2.get("refunded_amount")));
        Map<String, Object> refund2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = 990202");
        assertEquals("SUCCESS", refund2.get("status"));
        assertEquals("refund:late-pay:990202", refund2.get("idempotent_key"));
        assertEquals("PAY-DUP-2:late", refund2.get("out_refund_no"));
        assertEquals("50300888", refund2.get("third_refund_id"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) refund2.get("refund_amount")));

        // 第一笔支付单与订单状态不受影响（不让客户双扣、不回写订单）
        Map<String, Object> pay1 = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = ?", payment1Id);
        assertEquals("SUCCESS", pay1.get("status"));
        assertEquals(0, new BigDecimal("0.00").compareTo((BigDecimal) pay1.get("refunded_amount")));
        Map<String, Object> order = jdbcTemplate.queryForMap(
                "SELECT status, paid_amount, refunded_amount, version FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", order.get("status"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) order.get("paid_amount")));
        assertEquals(0, new BigDecimal("0.00").compareTo((BigDecimal) order.get("refunded_amount")));
        assertEquals(orderVersionBefore, ((Number) order.get("version")).intValue());
    }

    @Test
    void duplicateSuccessWhileOrderStillWaitPayAutoRefundsByCallbackAndFallbackScan() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        int orderVersionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        // 异常态：订单仍 WAIT_PAY，但较早已存在一笔 SUCCESS 支付单（较早主成功单 990601）
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990601, 'PAY-EARLY-601', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 20.00, 'SUCCESS', 'TX-EARLY-601',
                    'PAY-EARLY-601', 'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:1");
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990602, 'PAY-LATE-602', ?, ?, 9301, 'ORDER', 'WECHAT_APP', 20.00, 'PAYING', NULL,
                    'PAY-LATE-602', 'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_APP:1");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-DUP-1\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T20:10:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");

        // 路径词 1：真实加密回调（订单仍 WAIT_PAY 且已有另一笔 SUCCESS）→ 不抛错/不回滚，200 SUCCESS + 自动退款
        String resource = PaymentTestEnvironment.wechatPaymentResourceJson("PAY-LATE-602", "4200000301", 2000);
        String body = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", resource, "abcdef123456");
        HttpResponse<String> ack = postWechatNotify("/api/v1/payments/notify/wechat", body);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_APP:4200000301"));
        Map<String, Object> late = jdbcTemplate.queryForMap(
                "SELECT status, transaction_id, refunded_amount FROM biz_payment_record WHERE id = 990602");
        assertEquals("REFUNDED", late.get("status"));
        assertEquals("4200000301", late.get("transaction_id"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) late.get("refunded_amount")));
        Map<String, Object> outbox = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = 990602");
        assertEquals("SUCCESS", outbox.get("status"));
        assertEquals("refund:late-pay:990602", outbox.get("idempotent_key"));
        assertEquals("PAY-LATE-602:late", outbox.get("out_refund_no"));
        assertEquals("RF-DUP-1", outbox.get("third_refund_id"));
        Map<String, Object> early = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990601");
        assertEquals("SUCCESS", early.get("status"));
        assertEquals(0, new BigDecimal("0.00").compareTo((BigDecimal) early.get("refunded_amount")));
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals(orderVersionBefore, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));

        // 路径词 2：兜底补偿扫描（SUCCESS 支付单 + 同订单已有更早 SUCCESS 支付单 + 无退款记录）→ 补建 PENDING 并退回
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990603, 'PAY-DUP-603', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 20.00, 'SUCCESS', 'TX-DUP-603',
                    'PAY-DUP-603', 'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:2");
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-DUP-2\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T20:20:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");
        assertEquals(1, compensationService.compensateLatePaidPaymentsWithoutRefund());
        Map<String, Object> refundedDup = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990603");
        assertEquals("REFUNDED", refundedDup.get("status"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) refundedDup.get("refunded_amount")));
        Map<String, Object> fallbackRefund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = 990603");
        assertEquals("SUCCESS", fallbackRefund.get("status"));
        assertEquals("refund:late-pay:990603", fallbackRefund.get("idempotent_key"));
        assertEquals("PAY-DUP-603:late", fallbackRefund.get("out_refund_no"));
        assertEquals("RF-DUP-2", fallbackRefund.get("third_refund_id"));
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals(0, new BigDecimal("0.00").compareTo(jdbcTemplate.queryForObject(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = 990601", BigDecimal.class)));
        // 幂等：再次兜底扫描无候选、不双退
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
    }
}
