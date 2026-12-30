package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.alipay.AlipayAppGateway;
import com.beverage.platform.payment.service.PaymentNotifyService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 3（支付宝 RSA2）：App 下单签名串、RSA2 正确回调验签入账、
 * 篡改签名拒绝（PAY_422_002）、金额不符拒绝（PAY_409_003）。
 */
class PaymentAlipayIntegrationTest extends PaymentIntegrationTestSupport {

    @Autowired
    private AlipayAppGateway alipayGateway;
    @Autowired
    private PaymentNotifyService paymentNotifyService;

    private Map<String, String> decodeOrderStr(String orderStr) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : orderStr.split("&")) {
            int idx = pair.indexOf('=');
            String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            map.put(key, value);
        }
        return map;
    }

    @Test
    void alipayAppCreateReturnsSignedOrderStrAndRsa2CallbackMarksPaid() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "ALIPAY_APP");
        HttpResponse<String> created = postCreatePayment(ownerToken, orderId, "ALIPAY_APP");
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        assertEquals("ALIPAY_APP", data.path("channel").asText());
        assertEquals("20.00", data.path("amount").asText());
        assertEquals("PAYING", data.path("status").asText());
        assertTrue(data.path("prepayId").isNull());
        String orderStr = data.path("payParams").path("orderStr").asText();
        assertTrue(orderStr.length() > 20, "orderStr 不应为空");
        Map<String, String> params = decodeOrderStr(orderStr);
        assertEquals(PaymentTestEnvironment.ALIPAY_APP_ID, params.get("app_id"));
        assertEquals("alipay.trade.app.pay", params.get("method"));
        assertEquals("RSA2", params.get("sign_type"));
        assertTrue(params.get("biz_content").contains(data.path("paymentNo").asText()));
        assertNotNull(params.get("sign"));
        assertTrue(PaymentTestEnvironment.rsaVerify(PaymentTestEnvironment.ALIPAY_MERCHANT_KEY_PAIR.getPublic(),
                PaymentTestEnvironment.alipaySignContent(params), params.get("sign")), "orderStr 应为合法 RSA2 商户签名");

        String paymentNo = data.path("paymentNo").asText();
        long paymentId = data.path("paymentId").asLong();
        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT status, prepay_id, out_trade_no FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("PAYING", payRow.get("status"));
        assertEquals(null, payRow.get("prepay_id"));
        assertEquals(paymentNo, payRow.get("out_trade_no"));

        // RSA2 正确签名的异步通知 → 纯文本 success，订单 PAID_WAIT_PICK
        int versionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        Map<String, String> notifyParams = PaymentTestEnvironment.alipayNotifyParams(
                paymentNo, "2026123022001", "20.00");
        HttpResponse<String> ack = postForm("/api/v1/payments/notify/alipay", notifyParams);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("success", ack.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals(versionBefore + 1, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));
        Map<String, Object> paid = jdbcTemplate.queryForMap(
                "SELECT status, transaction_id FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("SUCCESS", paid.get("status"));
        assertEquals("2026123022001", paid.get("transaction_id"));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:ALIPAY_APP:2026123022001"));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", java.time.LocalDateTime.class, STORE));

        // 重复通知幂等：返回 success，订单 version 不再变化、日志仍 1 条
        HttpResponse<String> dup = postForm("/api/v1/payments/notify/alipay", notifyParams);
        assertEquals(200, dup.statusCode());
        assertEquals("success", dup.body());
        assertEquals(versionBefore + 1, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?", Integer.class,
                "pay:notify:ALIPAY_APP:2026123022001"));
    }

    @Test
    void alipayTamperedSignatureRejectedWithPay422002() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "ALIPAY_APP");
        HttpResponse<String> created = postCreatePayment(ownerToken, orderId, "ALIPAY_APP");
        assertEquals(200, created.statusCode(), created.body());
        String paymentNo = parse(created.body()).path("data").path("paymentNo").asText();
        long paymentId = parse(created.body()).path("data").path("paymentId").asLong();

        // 篡改 sign
        Map<String, String> tampered = PaymentTestEnvironment.alipayNotifyParams(paymentNo, "2026123022002", "20.00");
        String sign = tampered.get("sign");
        tampered.put("sign", (sign.startsWith("A") ? "B" : "A") + sign.substring(1));
        BizException direct = assertThrows(BizException.class, () -> alipayGateway.verifyNotify(tampered));
        assertEquals("PAY_422_002", direct.getErrorCode().code());
        HttpResponse<String> http = postForm("/api/v1/payments/notify/alipay", tampered);
        assertEquals(200, http.statusCode());
        assertEquals("failure", http.body());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("PAYING", paymentStatus(paymentId));

        // 签名有效但参数被篡改（total_amount 改小）
        Map<String, String> paramTampered = PaymentTestEnvironment.alipayNotifyParams(
                paymentNo, "2026123022002", "20.00");
        paramTampered.put("total_amount", "19.99");
        BizException tamperEx = assertThrows(BizException.class, () -> alipayGateway.verifyNotify(paramTampered));
        assertEquals("PAY_422_002", tamperEx.getErrorCode().code());
        HttpResponse<String> http2 = postForm("/api/v1/payments/notify/alipay", paramTampered);
        assertEquals("failure", http2.body());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_notify_log", Integer.class));
    }

    @Test
    void alipayAmountMismatchRejectedWithPay409003ThenGenuineNotifySucceeds() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "ALIPAY_APP");
        HttpResponse<String> created = postCreatePayment(ownerToken, orderId, "ALIPAY_APP");
        assertEquals(200, created.statusCode(), created.body());
        String paymentNo = parse(created.body()).path("data").path("paymentNo").asText();
        long paymentId = parse(created.body()).path("data").path("paymentId").asLong();

        // 签名正确但金额差 1 分（19.99 vs 20.00）
        Map<String, String> wrongAmount = PaymentTestEnvironment.alipayNotifyParams(
                paymentNo, "2026123022003", "19.99");
        HttpResponse<String> rejected = postForm("/api/v1/payments/notify/alipay", wrongAmount);
        assertEquals(200, rejected.statusCode());
        assertEquals("failure", rejected.body());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("PAYING", paymentStatus(paymentId));
        BizException ex = assertThrows(BizException.class,
                () -> paymentNotifyService.handleAlipayNotify(wrongAmount));
        assertEquals("PAY_409_003", ex.getErrorCode().code());

        // 正确金额（同 tradeNo）后续通知仍可正常入账
        Map<String, String> genuine = PaymentTestEnvironment.alipayNotifyParams(
                paymentNo, "2026123022003", "20.00");
        HttpResponse<String> ok = postForm("/api/v1/payments/notify/alipay", genuine);
        assertEquals(200, ok.statusCode());
        assertEquals("success", ok.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(paymentId));
    }
}
