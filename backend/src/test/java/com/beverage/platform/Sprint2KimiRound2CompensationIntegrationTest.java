package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.payment.service.RefundTxService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.github.tomakehurst.wiremock.client.WireMock;

import tools.jackson.databind.JsonNode;

/**
 * Kimi 第二轮增量复核回归：
 * 1) 兜底扫描绝不把已 REFUNDED 的旧支付单当成“仍有有效支付”而误退实际核销/入账的主支付（CREDIT_REPAY 与 ORDER）；
 * 2) 迟到/重复扣款自动退款 FAILED 不再静默漏退：先查单确认未成功 → 派生 :late:2 新尝试保留旧 FAILED 行，超限停止并 ALERT；
 * 3) 已开票订单经财务红冲（RED_FLUSHED）释放占用后可正常售后。
 */
@ExtendWith(OutputCaptureExtension.class)
class Sprint2KimiRound2CompensationIntegrationTest extends CreditIntegrationTestSupport {

    @Autowired
    private PaymentCompensationService compensationService;

    @Autowired
    private RefundTxService refundTxService;

    private void insertCreditRepayPayment(long id, String paymentNo, long repaymentId, String repaymentNo,
                                          String status, String transactionId) {
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount, status,
                     transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (?, ?, ?, ?, ?, 'CREDIT_REPAY', 'WECHAT_JSAPI', 100.00, ?, ?, ?, 'NOT_REQUIRED', 0.00, ?)
                """, id, paymentNo, repaymentId, repaymentNo, STORE, status, transactionId, paymentNo,
                "test:r2:credit-repay:" + paymentNo);
    }

    private void insertOrderPayment(long id, String paymentNo, long orderId, String orderNo, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount, status,
                     transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (?, ?, ?, ?, ?, 'ORDER', 'WECHAT_JSAPI', 20.00, ?, ?, ?, 'NOT_REQUIRED', 0.00, ?)
                """, id, paymentNo, orderId, orderNo, STORE, status,
                "SUCCESS".equals(status) ? "TX-" + paymentNo : null, paymentNo, "test:r2:order:" + paymentNo);
    }

    private void seedRepayBill(long accountId, long billId, long billOrderRowId) {
        seedCreditAccount(accountId, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(billId, accountId, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(billOrderRowId, billId, 73001L, STORE, "100.00");
    }

    @Test
    void settledCreditRepayMainPaymentIsNeverRefundedWhenEarlierLatePaymentAlreadyRefunded() throws Exception {
        seedCreditBase();
        seedRepayBill(9006L, 8311L, 93101L);
        long repaymentId = 777101L;
        jdbcTemplate.update("""
                INSERT INTO biz_credit_repayment
                    (id, repayment_no, account_id, store_id, amount, channel, status, allocated_amount,
                     surplus_amount, request_no, idempotent_key)
                VALUES (?, 'R2-REPAY-1', 9006, ?, 100.00, 'WECHAT_JSAPI', 'PENDING', 0.00, 0.00, 'R2-ON-1',
                        'repay:R2-ON-1')
                """, repaymentId, STORE);
        // P1(id 小) 与 P2(id 大) 同时 PAYING；先付 P2 核销还款单，后付 P1 触发迟到自动退款
        insertCreditRepayPayment(993101L, "PAY-R2-CR-P1", repaymentId, "R2-REPAY-1", "PAYING", null);
        insertCreditRepayPayment(993102L, "PAY-R2-CR-P2", repaymentId, "R2-REPAY-1", "PAYING", null);

        HttpResponse<String> p2Ack = deliverWechatPaidCallback("PAY-R2-CR-P2", "TXN-R2-CR-P2", 10000L);
        assertEquals(200, p2Ack.statusCode(), p2Ack.body());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals("SUCCESS", paymentStatus(993102L));

        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-CR-P1\",\"out_refund_no\":\"PAY-R2-CR-P1:late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:00:00+08:00\","
                        + "\"amount\":{\"total\":10000,\"refund\":10000}}");
        HttpResponse<String> p1Ack = deliverWechatPaidCallback("PAY-R2-CR-P1", "TXN-R2-CR-P1", 10000L);
        assertEquals(200, p1Ack.statusCode(), p1Ack.body());
        assertEquals("REFUNDED", paymentStatus(993101L));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE payment_id = ?", String.class, 993101L));
        assertEquals("CREDIT_REPAY", jdbcTemplate.queryForObject(
                "SELECT biz_type FROM biz_refund_record WHERE payment_id = ?", String.class, 993101L));

        // 兜底扫描连续执行 2 次：P2 为实际核销主支付，绝不能因 P1 已 REFUNDED 而被退还
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals("SUCCESS", paymentStatus(993102L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 993102L));
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", 993102L)));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));
    }

    @Test
    void settledOrderMainPaymentIsNeverRefundedWhenEarlierLatePaymentAlreadyRefunded() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        // P1(id 小) 与 P2(id 大) 同时 PAYING；先付 P2 入账订单，后付 P1 触发迟到自动退款
        insertOrderPayment(993201L, "PAY-R2-ORD-P1", orderId, orderNo, "PAYING");
        insertOrderPayment(993202L, "PAY-R2-ORD-P2", orderId, orderNo, "PAYING");

        HttpResponse<String> p2Ack = deliverWechatPaidCallback("PAY-R2-ORD-P2", "TXN-R2-ORD-P2", 2000L);
        assertEquals(200, p2Ack.statusCode(), p2Ack.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(993202L));

        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-ORD-P1\",\"out_refund_no\":\"PAY-R2-ORD-P1:late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");
        HttpResponse<String> p1Ack = deliverWechatPaidCallback("PAY-R2-ORD-P1", "TXN-R2-ORD-P1", 2000L);
        assertEquals(200, p1Ack.statusCode(), p1Ack.body());
        assertEquals("REFUNDED", paymentStatus(993201L));
        assertEquals("ORDER_CANCEL", jdbcTemplate.queryForObject(
                "SELECT biz_type FROM biz_refund_record WHERE payment_id = ?", String.class, 993201L));

        // 兜底扫描连续执行 2 次：已入账主支付 P2 始终保持 SUCCESS 且 0 条退款记录
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals("SUCCESS", paymentStatus(993202L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 993202L));
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", 993202L)));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
    }

    @Test
    void failedLateRefundIsRetriedWithNewAttemptAfterQueryNotFoundAndOldRowKept() throws Exception {
        seedCreditBase();
        seedRepayBill(9006L, 8312L, 93102L);
        String ownerToken = loginAndGetToken("13900009681");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_r2_retry");
        HttpResponse<String> created = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"100.00\",\"channel\":\"WECHAT_JSAPI\",\"requestNo\":\"R2-DUP-1\",\"openid\":\"o_test_openid\"}",
                ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long repaymentId = data.path("repaymentId").asLong();
        String repaymentNo = data.path("repaymentNo").asText();
        String p1No = data.path("paymentNo").asText();
        long p1Id = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_payment_record WHERE payment_no = ?", Long.class, p1No);
        HttpResponse<String> p1Ack = deliverWechatPaidCallback(p1No, "TXN-R2-DUP-P1", 10000L);
        assertEquals(200, p1Ack.statusCode(), p1Ack.body());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));

        // P2 为并发生成的较大 id 重复支付单：首次自动退款渠道返回 ABNORMAL -> FAILED（不静默漏退）
        long p2Id = p1Id + 10000L;
        String p2No = "PAY-R2-DUP-P2";
        insertCreditRepayPayment(p2Id, p2No, repaymentId, repaymentNo, "PAYING", null);
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-DUP-ABN\",\"out_refund_no\":\"" + p2No + ":late\",\"status\":\"ABNORMAL\","
                        + "\"amount\":{\"total\":10000,\"refund\":10000}}");
        HttpResponse<String> p2Ack = deliverWechatPaidCallback(p2No, "TXN-R2-DUP-P2", 10000L);
        assertEquals(200, p2Ack.statusCode(), p2Ack.body());
        Map<String, Object> failedRefund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:" + p2Id);
        assertEquals("FAILED", failedRefund.get("status"));
        long failedRefundId = ((Number) failedRefund.get("id")).longValue();
        assertEquals(p2No + ":late", failedRefund.get("out_refund_no"));
        assertEquals(0, ((Number) failedRefund.get("retry_count")).intValue());
        assertEquals("SUCCESS", paymentStatus(p2Id));

        // 补偿扫描：先查单旧尝试（NOT_FOUND）确认未退成功 -> 派生 :late:2 新尝试并经渠道退回 SUCCESS
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + p2No + ":late", 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-DUP-RETRY2\",\"out_refund_no\":\"" + p2No + ":late:2\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:10:00+08:00\","
                        + "\"amount\":{\"total\":10000,\"refund\":10000}}");
        assertEquals(1, compensationService.compensateLatePaidPaymentsWithoutRefund());

        // 旧 FAILED 行保留审计，新尝试 :late:2 成功，支付单累计退款完成置 REFUNDED
        Map<String, Object> oldRow = jdbcTemplate.queryForMap(
                "SELECT status, out_refund_no, error_msg FROM biz_refund_record WHERE id = ?", failedRefundId);
        assertEquals("FAILED", oldRow.get("status"));
        assertEquals(p2No + ":late", oldRow.get("out_refund_no"));
        assertNotNull(oldRow.get("error_msg"));
        Map<String, Object> retryRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:" + p2Id + ":2");
        assertEquals("SUCCESS", retryRow.get("status"));
        assertEquals(p2No + ":late:2", retryRow.get("out_refund_no"));
        assertEquals("RF-R2-DUP-RETRY2", retryRow.get("third_refund_id"));
        assertEquals(1, ((Number) retryRow.get("retry_count")).intValue());
        assertEquals("REFUNDED", paymentStatus(p2Id));
        assertEquals(0, bd("100.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", p2Id)));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));

        // 再跑 1 次不重复退款：无新退款行、无新的渠道退款请求
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(2, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", p2Id));
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(WireMock.postRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(WireMock.getRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds/" + p2No + ":late"))).size());
    }

    @Test
    void earlierLatePaymentRefundProcessingDoesNotTriggerRefundOfSettledMainOrderPayment() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertOrderPayment(993251L, "PAY-R2-PROC-P1", orderId, orderNo, "PAYING");
        insertOrderPayment(993252L, "PAY-R2-PROC-P2", orderId, orderNo, "PAYING");

        // P2(id 大) 先入账订单
        HttpResponse<String> p2Ack = deliverWechatPaidCallback("PAY-R2-PROC-P2", "TXN-R2-PROC-P2", 2000L);
        assertEquals(200, p2Ack.statusCode(), p2Ack.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(993252L));

        // P1(id 小) 迟到扣款触发自动退款，渠道同步返回 PROCESSING（P1 仍为 SUCCESS，退款单 PROCESSING）
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-PROC-P1\",\"out_refund_no\":\"PAY-R2-PROC-P1:late\",\"status\":\"PROCESSING\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");
        HttpResponse<String> p1Ack = deliverWechatPaidCallback("PAY-R2-PROC-P1", "TXN-R2-PROC-P1", 2000L);
        assertEquals(200, p1Ack.statusCode(), p1Ack.body());
        assertEquals("SUCCESS", paymentStatus(993251L));
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE payment_id = ?", String.class, 993251L));

        // P1 自动退款处于 PROCESSING 窗口：兜底扫描不得把真正入账的主支付 P2 误判为重复单再次退款
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals("SUCCESS", paymentStatus(993252L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 993252L));
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", 993252L)));
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE payment_id = ?", String.class, 993251L));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
    }

    @Test
    void earlierFailedLatePaymentIsRetriedAsP1WithNewAttemptAfterQueryNotFound() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertOrderPayment(993301L, "PAY-R2-P1LATE", orderId, orderNo, "PAYING");
        insertOrderPayment(993302L, "PAY-R2-P1MAIN", orderId, orderNo, "PAYING");

        // P2(id 大) 先入账订单；P1(id 小) 迟到扣款首次自动退款渠道返回 ABNORMAL -> FAILED
        assertEquals(200, deliverWechatPaidCallback("PAY-R2-P1MAIN", "TXN-R2-P1MAIN", 2000L).statusCode());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-P1-ABN\",\"out_refund_no\":\"PAY-R2-P1LATE:late\",\"status\":\"ABNORMAL\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");
        assertEquals(200, deliverWechatPaidCallback("PAY-R2-P1LATE", "TXN-R2-P1LATE", 2000L).statusCode());
        assertEquals("SUCCESS", paymentStatus(993301L));
        Map<String, Object> failedRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:993301");
        long failedRefundId = ((Number) failedRow.get("id")).longValue();
        assertEquals("FAILED", failedRow.get("status"));
        assertEquals("PAY-R2-P1LATE:late", failedRow.get("out_refund_no"));
        assertEquals(0, ((Number) failedRow.get("retry_count")).intValue());

        // 兜底扫描：P1(id 小) 存在 FAILED 自动退款 -> 先查单旧尝试 NOT_FOUND -> 派生 :late:2 重试成功
        // 同时 P2 仍不得被误判为重复单
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/PAY-R2-P1LATE:late", 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-R2-P1-RETRY2\",\"out_refund_no\":\"PAY-R2-P1LATE:late:2\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:20:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");
        assertEquals(1, compensationService.compensateLatePaidPaymentsWithoutRefund());

        Map<String, Object> oldRow = jdbcTemplate.queryForMap(
                "SELECT status, out_refund_no FROM biz_refund_record WHERE id = ?", failedRefundId);
        assertEquals("FAILED", oldRow.get("status"));
        assertEquals("PAY-R2-P1LATE:late", oldRow.get("out_refund_no"));
        Map<String, Object> retryRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE idempotent_key = ?", "refund:late-pay:993301:2");
        assertEquals("SUCCESS", retryRow.get("status"));
        assertEquals("PAY-R2-P1LATE:late:2", retryRow.get("out_refund_no"));
        assertEquals("RF-R2-P1-RETRY2", retryRow.get("third_refund_id"));
        assertEquals(1, ((Number) retryRow.get("retry_count")).intValue());
        assertEquals("REFUNDED", paymentStatus(993301L));
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", 993301L)));
        assertEquals("SUCCESS", paymentStatus(993302L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 993302L));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));

        // 再跑 1 次不重复退款、无额外渠道请求
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(2, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 993301L));
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(WireMock.postRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(WireMock.getRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds/PAY-R2-P1LATE:late"))).size());
    }

    @Test
    void lateRefundStopsRetryingAndAlertsAfterMaxAutoRetryCount(CapturedOutput output) throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        // P1(id 小) 为迟到单且存在 retry_count=5 的 FAILED 自动退款；P2(id 大, 994901) 为实际入账主支付
        insertOrderPayment(994900L, "PAY-R2-EXHAUST-LATE", orderId, orderNo, "SUCCESS");
        insertOrderPayment(994901L, "PAY-R2-EXHAUST-MAIN", orderId, orderNo, "SUCCESS");
        jdbcTemplate.update("UPDATE biz_order SET status = 'PAID_WAIT_PICK' WHERE id = ?", orderId);
        // 真实可达路径：PENDING 退款单经渠道 ABNORMAL 由 casFailed 置 FAILED（last_retry_time 置空），再模拟已重试耗尽 retry_count=5
        jdbcTemplate.update("""
                INSERT INTO biz_refund_record
                    (id, refund_no, payment_id, order_id, order_no, store_id, biz_type, refund_type, channel,
                     refund_amount, status, out_refund_no, reason, idempotent_key, retry_count)
                VALUES (996001, 'REF996001', 994900, ?, ?, ?, 'ORDER_CANCEL', 'ORIGINAL', 'WECHAT_JSAPI',
                        20.00, 'PENDING', 'PAY-R2-EXHAUST-LATE:late', 'LATE_PAY_AUTO_REFUND', 'refund:late-pay:994900', 0)
                """, orderId, orderNo, STORE);
        assertTrue(refundTxService.markFailed(996001L, "渠道退款状态: ABNORMAL"));
        assertEquals("FAILED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE id = 996001", String.class));
        assertEquals(null, jdbcTemplate.queryForObject(
                "SELECT last_retry_time FROM biz_refund_record WHERE id = 996001", java.time.LocalDateTime.class));
        jdbcTemplate.update("UPDATE biz_refund_record SET retry_count = 5 WHERE id = 996001");
        PaymentTestEnvironment.resetWireMock();

        // 首次扫描即打印 ALERT（不被 casFailed 的 last_retry_time 延迟）
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertTrue(output.getAll().contains("ALERT late payment auto refund exhausted"),
                "达到 retry_count>=5 应打印 ERROR ALERT 结构化告警");
        assertTrue(output.getAll().contains("paymentId=994900"));
        assertTrue(output.getAll().contains("retryCount=5"));
        assertEquals(1, occurrences(output.getAll(), "ALERT late payment auto refund exhausted"));

        // 再次执行：告警按 6 小时冷却去重不重复刷屏；P1/P2 状态与退款记录不变，无渠道请求
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(1, occurrences(output.getAll(), "ALERT late payment auto refund exhausted"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 994900L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", 994901L));
        assertEquals("SUCCESS", paymentStatus(994900L));
        assertEquals("SUCCESS", paymentStatus(994901L));
        assertEquals(0, PaymentTestEnvironment.wireMock().findAll(WireMock.postRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds"))).size());
        assertEquals(0, PaymentTestEnvironment.wireMock().findAll(WireMock.getRequestedFor(
                WireMock.urlPathMatching("/v3/refund/.*"))).size());
    }

    private static int occurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }
}
