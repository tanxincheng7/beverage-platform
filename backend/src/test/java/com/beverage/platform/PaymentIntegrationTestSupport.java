package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;

import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * Task 1.5 payment 集成测试支撑：复用订单域测试种子（门店 9301 / 用户 9680-9681 / SKU 8500 / 仓 7001），
 * 每个用例前清空支付/退款/回调日志与 WireMock 桩。
 */
public abstract class PaymentIntegrationTestSupport extends OrderIntegrationTestSupport {

    protected static final long OWNER = 9681;
    protected static final long STORE = 9301;
    protected static final long WAREHOUSE_USER = 9680;
    protected static final long SKU = 8500;

    @BeforeEach
    void resetPaymentWireMock() {
        PaymentTestEnvironment.resetWireMock();
    }

    protected void seedPaymentBase() {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(WAREHOUSE_USER, "13900009680", "仓库操作员", null, "WAREHOUSE");
        createUser(OWNER, "13900009681", "门店老板", null);
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(SKU, "支付饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, SKU, 10, 0, 10, 0);
    }

    protected long createStoreOrder(String ownerToken, int qty, String payChannel) throws Exception {
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(SKU, qty), "OWN_DELIVERY", payChannel, null, null), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        return parse(created.body()).path("data").path("id").asLong();
    }

    protected String orderNoOf(long orderId) {
        return jdbcTemplate.queryForObject("SELECT order_no FROM biz_order WHERE id = ?", String.class, orderId);
    }

    protected String orderStatus(long orderId) {
        return jdbcTemplate.queryForObject("SELECT status FROM biz_order WHERE id = ?", String.class, orderId);
    }

    protected String paymentStatus(long paymentId) {
        return jdbcTemplate.queryForObject("SELECT status FROM biz_payment_record WHERE id = ?", String.class, paymentId);
    }

    protected long paymentIdOf(long orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM biz_payment_record WHERE order_id = ? ORDER BY id DESC LIMIT 1", Long.class, orderId);
    }

    protected void stubWechatPayCreate(String channel, String prepayId) {
        String path = "WECHAT_APP".equals(channel) ? "/v3/pay/transactions/app" : "/v3/pay/transactions/jsapi";
        PaymentTestEnvironment.stubWechatPost(path, 200, "{\"prepay_id\":\"" + prepayId + "\"}");
    }

    protected HttpResponse<String> postCreatePayment(String ownerToken, long orderId, String channel) throws Exception {
        return postJson("/api/v1/store/payments",
                "{\"orderId\":" + orderId + ",\"channel\":\"" + channel + "\",\"openid\":\"o_test_openid\"}",
                ownerToken);
    }

    protected JsonNode createWechatPayment(String ownerToken, long orderId, String channel) throws Exception {
        HttpResponse<String> resp = postCreatePayment(ownerToken, orderId, channel);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data");
    }

    protected HttpResponse<String> postWechatNotify(String path, String body) throws Exception {
        return postWechatNotify(path, body, Instant.now().getEpochSecond());
    }

    protected HttpResponse<String> postWechatNotify(String path, String body, long timestamp) throws Exception {
        Map<String, String> headers = PaymentTestEnvironment.wechatCallbackHeaders(body, timestamp);
        return postJsonWithHeaders(path, body, null, headers);
    }

    /** 构造微信加密支付回调（TRANSACTION.SUCCESS，associated_data=transaction）并投递 */
    protected HttpResponse<String> deliverWechatPaidCallback(String paymentNo, String transactionId, long totalCents)
            throws Exception {
        String resource = PaymentTestEnvironment.wechatPaymentResourceJson(paymentNo, transactionId, totalCents);
        String body = PaymentTestEnvironment.encryptWechatEnvelope(
                "TRANSACTION.SUCCESS", "transaction", resource, "abcdef123456");
        return postWechatNotify("/api/v1/payments/notify/wechat", body);
    }

    /** 走完整链路创建已支付（PAID_WAIT_PICK）订单：下单 → 发起微信支付 → 真实加密回调 */
    protected long createPaidOrderViaWechat(String ownerToken, int qty, String channel) throws Exception {
        long orderId = createStoreOrder(ownerToken, qty, channel);
        stubWechatPayCreate(channel, "wx_prepay_" + orderId);
        JsonNode pay = createWechatPayment(ownerToken, orderId, channel);
        String paymentNo = pay.path("paymentNo").asText();
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "TX-" + paymentNo, qty * 1000L);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        return orderId;
    }

    protected HttpResponse<String> postForm(String path, Map<String, String> params) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(PaymentTestEnvironment.formEncode(params),
                        StandardCharsets.UTF_8))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
