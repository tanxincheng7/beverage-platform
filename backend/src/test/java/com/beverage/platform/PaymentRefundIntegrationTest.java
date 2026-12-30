package com.beverage.platform;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.payment.service.RefundCreateCommand;
import com.beverage.platform.payment.service.RefundService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2（续）与场景 5：真实 OrderRefundTriggerSpi 秒退联动 WireMock 退款 + 退款回调；
 * 退款回调差 1 分拒绝；PROCESSING 超时查单补偿；崩溃未发出 PENDING 以相同 out_refund_no 重试；
 * 累计退款超过实付金额拒绝 PAY_409_004；CREDIT 禁入支付表与发起支付 IDOR。
 */
class PaymentRefundIntegrationTest extends PaymentIntegrationTestSupport {

    @Autowired
    private PaymentCompensationService compensationService;
    @Autowired
    private OrderRefundTriggerSpi orderRefundTriggerSpi;
    @Autowired
    private RefundService refundService;

    private String stubRefundProcessing(String refundId, long totalCents, long refundCents) {
        String body = "{\"refund_id\":\"" + refundId + "\",\"status\":\"PROCESSING\",\"amount\":{\"total\":"
                + totalCents + ",\"refund\":" + refundCents + "}}";
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200, body);
        return body;
    }

    @Test
    void instantCancelTriggersWechatRefundAndRefundCallbackFinalizesOrder() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        stubRefundProcessing("50300001", 2000, 2000);

        // 秒退：事务内 REFUNDING + 释放库存 → 事务外真实 SPI 落退款单并调用 WireMock 退款（真签名校验）
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("REFUNDING", parse(cancelled.body()).path("data").path("status").asText());
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
        assertEquals("SUCCESS", paymentStatus(paymentId));
        assertEquals(0, new BigDecimal("0.00").compareTo(jdbcTemplate.queryForObject(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", BigDecimal.class, paymentId)));

        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE order_id = ?", orderId);
        assertEquals("PROCESSING", refundRow.get("status"));
        assertEquals(paymentId, ((Number) refundRow.get("payment_id")).longValue());
        assertEquals(orderNo + ":cancel", refundRow.get("out_refund_no"));
        assertEquals("50300001", refundRow.get("third_refund_id"));
        assertEquals("ORDER_CANCEL", refundRow.get("biz_type"));
        assertEquals("ORIGINAL", refundRow.get("refund_type"));
        assertEquals("WECHAT_JSAPI", refundRow.get("channel"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        assertEquals("order:instant-refund:" + orderId, refundRow.get("idempotent_key"));

        List<LoggedRequest> refundRequests = PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds")));
        assertEquals(1, refundRequests.size());
        JsonNode refundReq = parse(refundRequests.get(0).getBodyAsString());
        assertEquals(paymentNo, refundReq.path("out_trade_no").asText());
        assertEquals(orderNo + ":cancel", refundReq.path("out_refund_no").asText());
        assertEquals(2000, refundReq.path("amount").path("refund").asInt());
        assertEquals(2000, refundReq.path("amount").path("total").asInt());

        // 退款回调（associated_data=refund，AES-256-GCM 真加密）：REFUNDING → REFUNDED，绝不回滚为可发货态
        String resource = PaymentTestEnvironment.wechatRefundResourceJson(paymentNo, "TX-" + paymentNo,
                orderNo + ":cancel", "50300001", "SUCCESS", 2000, 2000);
        String callbackBody = PaymentTestEnvironment.encryptWechatEnvelope(
                "REFUND.SUCCESS", "refund", resource, "abcdef123456");
        HttpResponse<String> ack = postWechatNotify("/api/v1/payments/notify/wechat/refund", callbackBody);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());

        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT success_time FROM biz_refund_record WHERE order_id = ?", LocalDateTime.class, orderId));
        Map<String, Object> paymentAfter = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("REFUNDED", paymentAfter.get("status"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) paymentAfter.get("refunded_amount")));
        Map<String, Object> orderAfter = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount, paid_amount FROM biz_order WHERE id = ?", orderId);
        assertEquals("REFUNDED", orderAfter.get("status"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) orderAfter.get("refunded_amount")));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) orderAfter.get("paid_amount")));
        String idempotentKey = "pay:notify:WECHAT_JSAPI:refund:" + orderNo + ":cancel";
        Map<String, Object> logRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_notify_log WHERE idempotent_key = ?", idempotentKey);
        assertEquals("SUCCESS", logRow.get("status"));
        assertEquals("REFUND", logRow.get("biz_type"));

        // 重复退款回调：幂等 200 SUCCESS，不再改写订单/重复退款
        int versionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        HttpResponse<String> dup = postWechatNotify("/api/v1/payments/notify/wechat/refund", callbackBody);
        assertEquals(200, dup.statusCode(), dup.body());
        assertEquals("SUCCESS", parse(dup.body()).path("code").asText());
        assertEquals(versionBefore, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?", Integer.class, idempotentKey));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
    }

    @Test
    void refundCallbackAmountOffByOneCentIsRejectedThenGenuineCallbackFinalizes() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        stubRefundProcessing("50300011", 2000, 2000);
        assertEquals(200, postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken).statusCode());

        // 差 1 分：退款回调 amount.refund=1999 而退款单 2000 分 → 拒绝
        String badResource = PaymentTestEnvironment.wechatRefundResourceJson(paymentNo, "TX-" + paymentNo,
                orderNo + ":cancel", "50300011", "SUCCESS", 2000, 1999);
        String badBody = PaymentTestEnvironment.encryptWechatEnvelope(
                "REFUND.SUCCESS", "refund", badResource, "abcdef123456");
        HttpResponse<String> rejected = postWechatNotify("/api/v1/payments/notify/wechat/refund", badBody);
        assertEquals(400, rejected.statusCode(), rejected.body());
        assertTrue(parse(rejected.body()).path("message").asText().contains("PAY_409_003"), rejected.body());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(paymentId));

        // 正确金额回调 → 完结
        String goodResource = PaymentTestEnvironment.wechatRefundResourceJson(paymentNo, "TX-" + paymentNo,
                orderNo + ":cancel", "50300011", "SUCCESS", 2000, 2000);
        String goodBody = PaymentTestEnvironment.encryptWechatEnvelope(
                "REFUND.SUCCESS", "refund", goodResource, "abcdef123456");
        HttpResponse<String> ok = postWechatNotify("/api/v1/payments/notify/wechat/refund", goodBody);
        assertEquals(200, ok.statusCode(), ok.body());
        assertEquals("REFUNDED", orderStatus(orderId));
        assertEquals("REFUNDED", paymentStatus(paymentId));
    }

    @Test
    void staleProcessingRefundCompensatedByQueryRefundWithoutReRefund() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        String outRefundNo = orderNo + ":cancel";
        stubRefundProcessing("50300001", 2000, 2000);
        assertEquals(200, postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken).statusCode());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));

        // 超 3 分钟未收到退款回调：补偿服务 queryRefund 确认 SUCCESS
        jdbcTemplate.update(
                "UPDATE biz_refund_record SET update_time = DATE_SUB(NOW(), INTERVAL 4 MINUTE) WHERE order_id = ?",
                orderId);
        PaymentTestEnvironment.resetWireMock();
        String queryBody = "{\"refund_id\":\"50300001\",\"out_refund_no\":\"" + outRefundNo
                + "\",\"status\":\"SUCCESS\",\"success_time\":\"2026-12-30T18:00:00+08:00\","
                + "\"amount\":{\"total\":2000,\"refund\":2000}}";
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + outRefundNo, 200, queryBody);

        assertEquals(1, compensationService.compensateStaleRefunds(LocalDateTime.now()));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));
        assertEquals("REFUNDED", paymentStatus(paymentId));
        assertEquals("REFUNDED", orderStatus(orderId));
        assertEquals(0, new BigDecimal("20.00").compareTo(jdbcTemplate.queryForObject(
                "SELECT refunded_amount FROM biz_order WHERE id = ?", BigDecimal.class, orderId)));
        // 查单确认成功，绝不重复发起退款
        assertEquals(0, PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        assertEquals(0, compensationService.compensateStaleRefunds(LocalDateTime.now()));
    }

    @Test
    void pendingRefundFromFailedGatewayCallIsRetriedWithSameOutRefundNo() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        String outRefundNo = orderNo + ":cancel";

        // 首次退款调用渠道返回 500（模拟崩溃/系统繁忙）：退款单保持 PENDING + retry_count=1，订单保持 REFUNDING
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 500,
                "{\"code\":\"SYSTEM_ERROR\",\"message\":\"系统繁忙\"}");
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("REFUNDING", orderStatus(orderId));
        Map<String, Object> pending = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE order_id = ?", orderId);
        assertEquals("PENDING", pending.get("status"));
        assertEquals(1, ((Number) pending.get("retry_count")).intValue());
        assertEquals(outRefundNo, pending.get("out_refund_no"));
        assertNotNull(pending.get("error_msg"));

        // 超时补偿：查单 404 NOT_FOUND → 以相同 out_refund_no 重试退款 → SUCCESS
        jdbcTemplate.update(
                "UPDATE biz_refund_record SET update_time = DATE_SUB(NOW(), INTERVAL 4 MINUTE) WHERE order_id = ?",
                orderId);
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + outRefundNo, 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300002\",\"out_refund_no\":\"" + outRefundNo
                        + "\",\"status\":\"SUCCESS\",\"success_time\":\"2026-12-30T18:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");

        assertEquals(1, compensationService.compensateStaleRefunds(LocalDateTime.now()));
        Map<String, Object> done = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE order_id = ?", orderId);
        assertEquals("SUCCESS", done.get("status"));
        assertEquals("50300002", done.get("third_refund_id"));
        assertEquals(1, ((Number) done.get("retry_count")).intValue());
        assertEquals("REFUNDED", paymentStatus(paymentId));
        assertEquals("REFUNDED", orderStatus(orderId));

        List<LoggedRequest> retryRequests = PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds")));
        assertEquals(1, retryRequests.size());
        assertEquals(outRefundNo, parse(retryRequests.get(0).getBodyAsString()).path("out_refund_no").asText());
    }

    @Test
    void cumulativeRefundExceedingPaidAmountIsRejectedWithPay409004() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        stubRefundProcessing("50300100", 2000, 1500);

        RefundCreateCommand first = new RefundCreateCommand(paymentId, orderId, "WECHAT_JSAPI",
                "refund:test1:ORDER_CANCEL", orderNo + ":r1", bd("15.00"), "ORDER_CANCEL", "ORIGINAL", "partial-1");
        refundService.createRefundAndTrigger(first);
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE out_refund_no = ?", String.class, orderNo + ":r1"));

        // 累计 15.00 + 6.00 > 实付 20.00 → PAY_409_004，不产生第二张退款单、不调用渠道
        RefundCreateCommand second = new RefundCreateCommand(paymentId, orderId, "WECHAT_JSAPI",
                "refund:test2:ORDER_CANCEL", orderNo + ":r2", bd("6.00"), "ORDER_CANCEL", "ORIGINAL", "partial-2");
        BizException ex = assertThrows(BizException.class, () -> refundService.createRefundAndTrigger(second));
        assertEquals("PAY_409_004", ex.getErrorCode().code());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals(1, PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds"))).size());

        // 相同幂等键重复触发：幂等返回既有退款单，不重复插单/不重复调用渠道
        refundService.createRefundAndTrigger(first);
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals(1, PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        // 未达全额退款完成，支付单与订单保持原状
        assertEquals("SUCCESS", paymentStatus(paymentIdOf(orderId)));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
    }

    @Test
    void creditAndOfflineChannelRejectedForOnlinePayAndStoreIdorForbidden() throws Exception {
        seedPaymentBase();
        createUser(9682, "13900009682", "门店老板B", null);
        createOwnedStore(9302, 9682, "APPROVED", "330000", "330100", "STANDARD", 1);
        String ownerToken = loginAndGetToken("13900009681");
        String ownerBToken = loginAndGetToken("13900009682");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");

        // CREDIT 严禁作为支付渠道写入 biz_payment_record
        HttpResponse<String> creditResp = postCreatePayment(ownerToken, orderId, "CREDIT");
        assertEquals(422, creditResp.statusCode(), creditResp.body());
        assertEquals("PAY_422_001", parse(creditResp.body()).path("code").asText());
        HttpResponse<String> offlineResp = postCreatePayment(ownerToken, orderId, "OFFLINE_TRANSFER");
        assertEquals(422, offlineResp.statusCode(), offlineResp.body());
        assertEquals("PAY_422_001", parse(offlineResp.body()).path("code").asText());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_payment_record", Integer.class));

        // IDOR：门店 B 不能为门店 A 的订单发起支付
        HttpResponse<String> idor = postCreatePayment(ownerBToken, orderId, "WECHAT_JSAPI");
        assertEquals(403, idor.statusCode(), idor.body());
        assertEquals("ORDER_403_001", parse(idor.body()).path("code").asText());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_payment_record", Integer.class));
    }

    @Test
    void latePaymentAfterOrderCancelledIsAutoRefundedAndOrderStaysCancelled() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_late_prepay");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        long paymentId = pay.path("paymentId").asLong();
        String paymentNo = pay.path("paymentNo").asText();
        // 订单尚未支付（WAIT_PAY + PAYING 支付单）：门店主动取消成功，取消后置钩子调用渠道 closeOrder
        PaymentTestEnvironment.stubWechatPost("/v3/pay/transactions/out-trade-no/" + paymentNo + "/close", 204, "");
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("CANCELLED", orderStatus(orderId));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(postRequestedFor(
                urlPathEqualTo("/v3/pay/transactions/out-trade-no/" + paymentNo + "/close"))).size());
        assertEquals("PAYING", paymentStatus(paymentId));

        // 客户仍用既有 prepay 完成支付：迟到回调不得回写已取消订单，自动发起原路退款（渠道同步返回 SUCCESS）
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-LATE-001\",\"status\":\"SUCCESS\",\"success_time\":\"2026-12-30T19:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "4200000088", 2000);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());

        assertEquals("CANCELLED", orderStatus(orderId));
        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT status, transaction_id, refunded_amount FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("REFUNDED", payRow.get("status"));
        assertEquals("4200000088", payRow.get("transaction_id"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) payRow.get("refunded_amount")));
        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE order_id = ?", orderId);
        assertEquals("SUCCESS", refundRow.get("status"));
        assertEquals("RF-LATE-001", refundRow.get("third_refund_id"));
        assertEquals(paymentNo + ":late", refundRow.get("out_refund_no"));
        assertEquals("refund:late-pay:" + paymentId, refundRow.get("idempotent_key"));
        assertEquals("ORDER_CANCEL", refundRow.get("biz_type"));
        assertEquals("ORIGINAL", refundRow.get("refund_type"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE idempotent_key = ?", String.class,
                "pay:notify:WECHAT_JSAPI:4200000088"));

        // 重复投递同一回调：仍 200 SUCCESS；退款单仅 1 条、不重复调用退款渠道、订单保持 CANCELLED
        int orderVersionAfter = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        HttpResponse<String> dup = deliverWechatPaidCallback(paymentNo, "4200000088", 2000);
        assertEquals(200, dup.statusCode(), dup.body());
        assertEquals("SUCCESS", parse(dup.body()).path("code").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals(1, PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        assertEquals(orderVersionAfter, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));
        assertEquals("CANCELLED", orderStatus(orderId));
    }

    @Test
    void latePaymentRefundOutboxSurvivesGatewayOutageAndCompensationCompletes() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_outbox_prepay");
        JsonNode pay = createWechatPayment(ownerToken, orderId, "WECHAT_JSAPI");
        long paymentId = pay.path("paymentId").asLong();
        String paymentNo = pay.path("paymentNo").asText();
        PaymentTestEnvironment.stubWechatPost(
                "/v3/pay/transactions/out-trade-no/" + paymentNo + "/close", 204, "");
        assertEquals(200, postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken).statusCode());
        assertEquals("CANCELLED", orderStatus(orderId));

        // 渠道退款宕机（500 真签名错误应答）：回调仍 200 SUCCESS，outbox PENDING 退款单已与入账同一事务落库
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 500,
                "{\"code\":\"SYSTEM_ERROR\",\"message\":\"系统繁忙\"}");
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "4200000091", 2000);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());
        Map<String, Object> outbox = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:" + paymentId);
        assertEquals("PENDING", outbox.get("status"));
        assertEquals(paymentNo + ":late", outbox.get("out_refund_no"));
        assertEquals(paymentId, ((Number) outbox.get("payment_id")).longValue());
        assertTrue(((Number) outbox.get("retry_count")).intValue() >= 1);
        assertEquals("SUCCESS", paymentStatus(paymentId));
        assertEquals("CANCELLED", orderStatus(orderId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));

        // 渠道重投同一回调：notify 日志已 SUCCESS 直接幂等 200；退款单仍仅 1 条（不双退，不重复发送）
        HttpResponse<String> dup = deliverWechatPaidCallback(paymentNo, "4200000091", 2000);
        assertEquals(200, dup.statusCode(), dup.body());
        assertEquals("SUCCESS", parse(dup.body()).path("code").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        List<LoggedRequest> attempts = PaymentTestEnvironment.wireMock()
                .findAll(postRequestedFor(urlPathEqualTo("/v3/refund/domestic/refunds")));
        assertEquals(1, attempts.size());
        assertEquals(paymentNo + ":late", parse(attempts.get(0).getBodyAsString()).path("out_refund_no").asText());

        // 渠道恢复：补偿服务按同一 out_refund_no 查单（404）→ 重试退款 → 完结
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + paymentNo + ":late", 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300999\",\"out_refund_no\":\"" + paymentNo + ":late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T19:30:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");
        assertEquals(1, compensationService.compensateStaleRefunds(LocalDateTime.now().plusMinutes(4)));
        Map<String, Object> done = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:" + paymentId);
        assertEquals("SUCCESS", done.get("status"));
        assertEquals("50300999", done.get("third_refund_id"));
        assertEquals("REFUNDED", paymentStatus(paymentId));
        assertEquals(0, bd("20.00").compareTo(jdbcTemplate.queryForObject(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", BigDecimal.class, paymentId)));
        assertEquals("CANCELLED", orderStatus(orderId));
    }

    @Test
    void compensationBackfillsMissingLatePaymentRefundForCancelledOrder() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        // 人为构造异常态：已 SUCCESS 的支付单 + 订单 CANCELLED + 不存在任何退款单
        jdbcTemplate.update("UPDATE biz_order SET status = 'CANCELLED' WHERE id = ?", orderId);
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300777\",\"out_refund_no\":\"" + paymentNo + ":late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T19:40:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");

        assertEquals(1, compensationService.compensateLatePaidPaymentsWithoutRefund());
        Map<String, Object> refund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = ?", paymentId);
        assertEquals("SUCCESS", refund.get("status"));
        assertEquals("refund:late-pay:" + paymentId, refund.get("idempotent_key"));
        assertEquals(paymentNo + ":late", refund.get("out_refund_no"));
        assertEquals("50300777", refund.get("third_refund_id"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) refund.get("refund_amount")));
        assertEquals("REFUNDED", paymentStatus(paymentId));
        assertEquals("CANCELLED", orderStatus(orderId));

        // 再次执行幂等：无候选、不双退
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
    }

    @Test
    void syncSuccessPartialRefundOnlyUpdatesPaymentWithoutOrderWriteback() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-PART-001\",\"status\":\"SUCCESS\",\"success_time\":\"2026-12-30T18:30:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":500}}");
        refundService.createRefundAndTrigger(new RefundCreateCommand(paymentId, orderId, "WECHAT_JSAPI",
                "refund:partial:ORDER_CANCEL", orderNo + ":partial1", bd("5.00"), "ORDER_CANCEL", "ORIGINAL",
                "sync partial refund"));

        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT status, refund_amount FROM biz_refund_record WHERE out_refund_no = ?", orderNo + ":partial1");
        assertEquals("SUCCESS", refundRow.get("status"));
        assertEquals(0, bd("5.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("SUCCESS", payRow.get("status"));
        assertEquals(0, bd("5.00").compareTo((BigDecimal) payRow.get("refunded_amount")));
        Map<String, Object> orderRow = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", orderRow.get("status"));
        assertEquals(0, bd("0.00").compareTo((BigDecimal) orderRow.get("refunded_amount")));
    }

    @Test
    void refundBindsToExplicitEarlierPaymentAmongMultipleSuccessPayments() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        // 异常态：同一订单存在两笔 SUCCESS 支付单（跨渠道/不同金额）：较早 A=20.00(WECHAT_JSAPI)，B=15.00(WECHAT_APP)
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990501, 'PAY-MULTI-A', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 20.00, 'SUCCESS', 'TX-A', 'PAY-MULTI-A',
                    'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:1");
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990502, 'PAY-MULTI-B', ?, ?, 9301, 'ORDER', 'WECHAT_APP', 15.00, 'SUCCESS', 'TX-B', 'PAY-MULTI-B',
                    'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_APP:1");
        // 对较早 payment_id=990501 退款 18.00（> 另一笔 15.00 但 <= 本笔 20.00）：必须精确挂在本笔，不误报 REFUND_EXCEEDS
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-MULTI-A\",\"out_refund_no\":\"" + orderNo + ":multiA\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T20:00:00+08:00\",\"amount\":{\"total\":2000,\"refund\":1800}}");
        refundService.createRefundAndTrigger(new RefundCreateCommand(990501L, orderId, "WECHAT_JSAPI",
                "refund:multi:A", orderNo + ":multiA", bd("18.00"), "ORDER_CANCEL", "ORIGINAL", "multi bind"));
        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE out_refund_no = ?", orderNo + ":multiA");
        assertEquals(990501L, ((Number) refundRow.get("payment_id")).longValue());
        assertEquals("SUCCESS", refundRow.get("status"));
        assertEquals(0, bd("18.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        Map<String, Object> payA = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990501");
        assertEquals("SUCCESS", payA.get("status"));
        assertEquals(0, bd("18.00").compareTo((BigDecimal) payA.get("refunded_amount")));
        Map<String, Object> payB = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990502");
        assertEquals("SUCCESS", payB.get("status"));
        assertEquals(0, bd("0.00").compareTo((BigDecimal) payB.get("refunded_amount")));

        // 强校验：paymentId 所属订单与 command.orderId 不一致 → 拒绝
        BizException mismatch = assertThrows(BizException.class, () -> refundService.createRefundAndTrigger(
                new RefundCreateCommand(990501L, 999999L, "WECHAT_JSAPI", "refund:multi:bad", orderNo + ":bad",
                        bd("1.00"), "ORDER_CANCEL", "ORIGINAL", "bad")));
        assertEquals("COMMON_400_001", mismatch.getErrorCode().code());
        // 强校验：渠道与支付单不一致 → 拒
        BizException channelMismatch = assertThrows(BizException.class, () -> refundService.createRefundAndTrigger(
                new RefundCreateCommand(990501L, orderId, "WECHAT_APP", "refund:multi:bad2", orderNo + ":bad2",
                        bd("1.00"), "ORDER_CANCEL", "ORIGINAL", "bad")));
        assertEquals("PAY_422_001", channelMismatch.getErrorCode().code());
    }

    @Test
    void instantRefundSpiDeterministicallyBindsPrimarySuccessPaymentWhenMultipleCandidates() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        // 订单快照主成功单：实付 20.00 / 渠道 WECHAT_JSAPI；同订单同渠道另有一笔 15.00 SUCCESS 支付单
        jdbcTemplate.update("UPDATE biz_order SET paid_amount = 20.00, pay_channel = 'WECHAT_JSAPI' WHERE id = ?", orderId);
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990511, 'PAY-SPI-A', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 20.00, 'SUCCESS', 'TX-SPI-A', 'PAY-SPI-A',
                    'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:1");
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990512, 'PAY-SPI-B', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 15.00, 'SUCCESS', 'TX-SPI-B', 'PAY-SPI-B',
                    'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:2");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-SPI-A\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T20:30:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");
        orderRefundTriggerSpi.triggerRefund(new OrderRefundRequest(orderId, orderNo, orderNo + ":cancel",
                bd("20.00"), "WECHAT_JSAPI", "SELF_INSTANT_REFUND"));
        Map<String, Object> refund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "order:instant-refund:" + orderId);
        assertEquals(990511L, ((Number) refund.get("payment_id")).longValue());
        assertEquals("SUCCESS", refund.get("status"));
        Map<String, Object> payA = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990511");
        assertEquals("REFUNDED", payA.get("status"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) payA.get("refunded_amount")));
        Map<String, Object> payB = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990512");
        assertEquals("SUCCESS", payB.get("status"));
        assertEquals(0, bd("0.00").compareTo((BigDecimal) payB.get("refunded_amount")));
    }
}
