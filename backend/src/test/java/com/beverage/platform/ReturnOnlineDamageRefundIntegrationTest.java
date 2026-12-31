package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 4：破损仅退款（无图 422 RETURN_422_001；有图审批后经 WireMock 部分退款成功，不退运费、不入库、
 * 原订单不误改 REFUNDED 且不被 PaymentCompensationService 条件 (c) 误退全额）；
 * 以及异步退款 PROCESSING → 退款回调 → 退货单 COMPLETED（订单 refunded_amount 仅预占一次不重复累加）。
 */
class ReturnOnlineDamageRefundIntegrationTest extends ReturnIntegrationTestSupport {

    @Autowired
    private PaymentCompensationService compensationService;

    @Test
    void damageRefundRequiresEvidenceAndSyncPartialRefundKeepsOrderStatus() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        long itemId = orderItemId(orderId, "NORMAL");

        // 破损理赔无凭证照片 → 422 RETURN_422_001
        HttpResponse<String> noImage = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null, "[]",
                returnItemsJson(itemId, 1));
        assertEquals(422, noImage.statusCode(), noImage.body());
        assertEquals("RETURN_422_001", parse(noImage.body()).path("code").asText());

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-1.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode data = parse(submitted.body()).path("data");
        long returnId = data.path("id").asLong();
        assertEquals("PENDING", data.path("status").asText());
        assertEquals(0, bd("10.00").compareTo(bd(data.path("goodsRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(data.path("freightRefundAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(data.path("actualRefundAmount").asText())));
        assertEquals("https://example.com/damage-1.jpg", data.path("evidenceImages").get(0).asText());

        stubWechatRefundSuccess("RF-AS-001", 2000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("COMPLETED", approvedData.path("status").asText());
        assertEquals("ORIGINAL", approvedData.path("refundType").asText());
        assertNotNull(approvedData.path("refundId").asText());
        assertEquals(0, bd("10.00").compareTo(bd(approvedData.path("actualRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(approvedData.path("freightRefundAmount").asText())));
        assertEquals(1, approvedData.path("items").size());
        assertTrue(approvedData.path("items").get(0).path("disposeType").isNull());

        // 原订单部分退款：保持履约状态，不误改 REFUNDED/CANCELLED，不写 SELF_INSTANT_REFUND
        Map<String, Object> orderRow = jdbcTemplate.queryForMap(
                "SELECT status, cancel_type, refunded_amount, paid_amount FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", orderRow.get("status"));
        assertNull(orderRow.get("cancel_type"));
        assertEquals(0, bd("10.00").compareTo((BigDecimal) orderRow.get("refunded_amount")));
        // DAMAGE_REFUND 不入库
        assertEquals(10, intField(stockRow(WH_DEFAULT, SKU), "physical_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "scrap_qty"));

        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE return_id = ?", returnId);
        assertEquals(paymentId, ((Number) refundRow.get("payment_id")).longValue());
        assertEquals(orderId, ((Number) refundRow.get("order_id")).longValue());
        assertEquals(STORE, ((Number) refundRow.get("store_id")).longValue());
        assertEquals("DAMAGE_REFUND", refundRow.get("biz_type"));
        assertEquals("ORIGINAL", refundRow.get("refund_type"));
        assertEquals("WECHAT_JSAPI", refundRow.get("channel"));
        assertEquals(0, bd("10.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        assertEquals("SUCCESS", refundRow.get("status"));
        String returnNo = jdbcTemplate.queryForObject(
                "SELECT return_no FROM biz_return_order WHERE id = ?", String.class, returnId);
        assertEquals("refund:" + returnId + ":ORIGINAL", refundRow.get("idempotent_key"));
        assertEquals(returnNo + ":R", refundRow.get("out_refund_no"));

        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("SUCCESS", payRow.get("status"));
        assertEquals(0, bd("10.00").compareTo((BigDecimal) payRow.get("refunded_amount")));
        assertEquals(paymentNo, jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId));

        // 防 Sprint1 条件(c) 误退全额：订单非 REFUNDING/SELF_INSTANT_REFUND，补偿扫描不得再退
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", orderId));

        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        var event = TestOrderReturnCompletedHookRecorder.events().get(0);
        assertEquals(orderId, event.orderId());
        assertEquals(returnId, event.returnId());
        assertEquals(0, bd("10.00").compareTo(event.returnMainAmount()));
        assertEquals(0, bd("20.00").compareTo(event.orderMainPaidAmount()));
        assertEquals(false, event.fullOrderReturn());
        assertNotNull(event.completedAt());
    }

    @Test
    void asyncRefundProcessingThenCallbackCompletesReturnWithoutDoubleCounting() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        long itemId = orderItemId(orderId, "NORMAL");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-2.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        String returnNo = parse(submitted.body()).path("data").path("returnNo").asText();

        stubWechatRefundProcessing("RF-AS-002", 2000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("APPROVED", approvedData.path("status").asText());
        assertEquals("ORIGINAL", approvedData.path("refundType").asText());
        // 就绪事务内已原子预占订单退款上限
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE return_id = ?", String.class, returnId));
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", paymentId)));
        assertEquals(0, TestOrderReturnCompletedHookRecorder.events().size());

        HttpResponse<String> ack = deliverWechatRefundCallback(paymentNo, "TX-" + paymentNo, returnNo + ":R",
                "RF-AS-002", 2000, 1000);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE return_id = ?", String.class, returnId));
        assertEquals("SUCCESS", parse(ack.body()).path("code").asText());
        assertEquals("COMPLETED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, returnId));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        // 订单 refunded_amount 仅预占一次，回调完成不重复累加
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", paymentId)));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());

        // 回调重放幂等：不重复完成/不重复触发钩子/不重复累加
        HttpResponse<String> replay = deliverWechatRefundCallback(paymentNo, "TX-" + paymentNo, returnNo + ":R",
                "RF-AS-002", 2000, 1000);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(
                com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor(
                        com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo("/v3/refund/domestic/refunds")))
                .size());
    }

    @Test
    void completedPartialRefundBlocksSelfCancelToAvoidDoubleRefundDeadlock() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-block.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        stubWechatRefundSuccess("RF-BLOCK-001", 2000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));

        // 已发生部分售后退款：禁止自助秒退（否则会按 paid_amount 全额重复退款并卡死在 REFUNDING）
        HttpResponse<String> cancel = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, cancel.statusCode(), cancel.body());
        assertEquals("ORDER_409_001", parse(cancel.body()).path("code").asText());
        Map<String, Object> orderRow = jdbcTemplate.queryForMap(
                "SELECT status, cancel_type, refunded_amount FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", orderRow.get("status"));
        assertNull(orderRow.get("cancel_type"));
        assertEquals(0, bd("10.00").compareTo((BigDecimal) orderRow.get("refunded_amount")));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", orderId));
    }

    @Test
    void onlineTriggerFailureKeepsReadyStateAndApproveRetryReTriggersIdempotently() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-retry.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();

        // 模拟原支付单解析失败（支付记录暂不可见）：线上触发失败被捕获，退货单保持就绪 + 已预占上限
        jdbcTemplate.update("UPDATE biz_payment_record SET status = 'FAILED' WHERE id = ?", paymentId);
        HttpResponse<String> firstApprove = approveReturn(adminToken, returnId);
        assertEquals(200, firstApprove.statusCode(), firstApprove.body());
        assertEquals("APPROVED", parse(firstApprove.body()).path("data").path("status").asText());
        assertEquals("ORIGINAL", parse(firstApprove.body()).path("data").path("refundType").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE return_id = ?", returnId));
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(0, TestOrderReturnCompletedHookRecorder.events().size());

        // 恢复支付单并幂等重试 approve：同一幂等键 refund:{returnId}:ORIGINAL 重新触发并完成
        jdbcTemplate.update("UPDATE biz_payment_record SET status = 'SUCCESS' WHERE id = ?", paymentId);
        stubWechatRefundSuccess("RF-RETRY-001", 2000, 1000);
        HttpResponse<String> retry = approveReturn(adminToken, returnId);
        assertEquals(200, retry.statusCode(), retry.body());
        assertEquals("COMPLETED", parse(retry.body()).path("data").path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_refund_record WHERE return_id = ? "
                + "AND idempotent_key = ? AND status = 'SUCCESS'", returnId, "refund:" + returnId + ":ORIGINAL"));
        // 订单 refunded_amount 只在就绪时预占一次，不重复累加
        assertEquals(0, bd("10.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", paymentId)));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        assertEquals(paymentNo, jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId));
    }
}
