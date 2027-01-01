package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.payment.service.PaymentRecordTxService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.github.tomakehurst.wiremock.client.WireMock;

import tools.jackson.databind.JsonNode;

/**
 * Kimi 红队 Sprint 2 修复回归（payment/order 侧）：
 * 1) 赊销线上还款 P1 已结清后 P2 重复支付回调自动落 PENDING 退款单并原路退回；非 PENDING 还款单禁止再发起支付；
 * 2) 未出库订单禁止 RETURN_GOODS；未出库 DAMAGE_REFUND 不入库而是释放 locked_qty；在途售后拦截配货/出库；部分退款后按剩余数量出库；
 * 3) 线上售后退款 FAILED 经 retry-refund 先查旧单确认未退成功后派生 :R2 新尝试并收敛 COMPLETED（旧 FAILED 行保留）。
 */
class Sprint2RedTeamPaymentReturnIntegrationTest extends ReturnIntegrationTestSupport {

    @Autowired
    private PaymentRecordTxService paymentRecordTxService;

    @Autowired
    private PaymentCompensationService compensationService;

    @Test
    void duplicateCreditRepayPaymentAfterSettledIsAutoRefundedAndNonPendingRepaymentRejected() throws Exception {
        seedCreditBase();
        long accountId = 9006L;
        seedCreditAccount(accountId, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8301L, accountId, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(93001L, 8301L, 73001L, STORE, "100.00");
        String ownerToken = loginAndGetToken("13900009681");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_dup_repay");

        HttpResponse<String> created = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"100.00\",\"channel\":\"WECHAT_JSAPI\",\"requestNo\":\"DUP-ON-1\",\"openid\":\"o_test_openid\"}",
                ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long repaymentId = data.path("repaymentId").asLong();
        String repaymentNo = data.path("repaymentNo").asText();
        String p1No = data.path("paymentNo").asText();

        HttpResponse<String> p1Ack = deliverWechatPaidCallback(p1No, "TXN-REP-P1", 10000L);
        assertEquals(200, p1Ack.statusCode(), p1Ack.body());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8301", String.class));

        // 已结清（非 PENDING）还款单不得再创建新的 CREDIT_REPAY 支付单
        BizException rejected = assertThrows(BizException.class, () -> paymentRecordTxService
                .prepareCreditRepayPayment(repaymentId, repaymentNo, STORE, bd("100.00"), PaymentChannel.WECHAT_JSAPI));
        assertEquals("CREDIT_409_004", rejected.getErrorCode().code());

        // 模拟早先并发产生的第二笔 P2 支付单（PAYING）又收到渠道扣款成功回调
        long p2Id = 991001L;
        String p2No = "PAY-DUP-REPAY-P2";
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount, status,
                     out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (?, ?, ?, ?, ?, 'CREDIT_REPAY', 'WECHAT_JSAPI', 100.00, 'PAYING',
                        ?, 'NOT_REQUIRED', 0.00, ?)
                """, p2Id, p2No, repaymentId, repaymentNo, STORE, p2No, "test:p2:credit-repay:" + p2Id);
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-CR-DUP-001\",\"out_refund_no\":\"" + p2No
                        + ":late\",\"status\":\"SUCCESS\",\"success_time\":\"2027-01-01T10:00:00+08:00\","
                        + "\"amount\":{\"total\":10000,\"refund\":10000}}");

        HttpResponse<String> p2Ack = deliverWechatPaidCallback(p2No, "TXN-REP-P2", 10000L);
        assertEquals(200, p2Ack.statusCode(), p2Ack.body());
        assertEquals("SUCCESS", parse(p2Ack.body()).path("code").asText());

        // P2 自动落 PENDING 退款单并经 WireMock 原路退回：退款单 biz_type=CREDIT_REPAY、绑定 paymentId、最终 SUCCESS
        Map<String, Object> refund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = ?", p2Id);
        assertEquals("SUCCESS", refund.get("status"));
        assertEquals("CREDIT_REPAY", refund.get("biz_type"));
        assertEquals(repaymentId, ((Number) refund.get("order_id")).longValue());
        assertEquals(p2No + ":late", refund.get("out_refund_no"));
        assertEquals("refund:late-pay:" + p2Id, refund.get("idempotent_key"));
        assertMoney("100.00", (BigDecimal) refund.get("refund_amount"));
        assertEquals("REFUNDED", paymentStatus(p2Id));
        assertMoney("100.00", dec("SELECT refunded_amount FROM biz_payment_record WHERE id = ?", p2Id));

        // 还款单不双核销、不双记账：仅一笔核销流水，账单已结清金额不变
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));
        assertMoney("100.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8301"));

        // 兜底补偿扫描：构造同 repayment_id 更早成功支付单 + 当前成功支付单无退款记录的异常场景
        long repayment2 = 777001L;
        long oldP1 = 992001L;
        long newP2 = 992002L;
        insertCreditRepayPayment(oldP1, "PAY-CR-BACK-1", repayment2, "REPAY-BACK-1", "SUCCESS", "TXN-BACK-1");
        insertCreditRepayPayment(newP2, "PAY-CR-BACK-2", repayment2, "REPAY-BACK-1", "SUCCESS", "TXN-BACK-2");
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-CR-BACK-2\",\"out_refund_no\":\"PAY-CR-BACK-2:late\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:05:00+08:00\","
                        + "\"amount\":{\"total\":5000,\"refund\":5000}}");
        assertTrue(compensationService.compensateLatePaidPaymentsWithoutRefund() >= 1);
        Map<String, Object> backRefund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = ?", newP2);
        assertEquals("SUCCESS", backRefund.get("status"));
        assertEquals("CREDIT_REPAY", backRefund.get("biz_type"));
        assertEquals("REFUNDED", paymentStatus(newP2));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE payment_id = ?", oldP1));
    }

    private void insertCreditRepayPayment(long id, String paymentNo, long repaymentId, String repaymentNo,
                                          String status, String transactionId) {
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount, status,
                     transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (?, ?, ?, ?, ?, 'CREDIT_REPAY', 'WECHAT_JSAPI', 50.00, ?, ?, ?, 'NOT_REQUIRED', 0.00, ?)
                """, id, paymentNo, repaymentId, repaymentNo, STORE, status, transactionId, paymentNo,
                "test:back:" + paymentNo);
    }

    @Test
    void unshippedReturnGoodsRejectedAndUnshippedOfflineDamageRefundReleasesAllLockedStock() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();

        // 现结未出库订单禁止申请 RETURN_GOODS 实物退货入库
        long cashOrder = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long cashItem = orderItemId(cashOrder, "NORMAL");
        HttpResponse<String> returnGoods = submitReturn(ownerToken, cashOrder, "RETURN_GOODS", null, "[]",
                returnItemsJson(cashItem, 1));
        assertEquals(409, returnGoods.statusCode(), returnGoods.body());
        assertEquals("RETURN_409_001", parse(returnGoods.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_order WHERE order_id = ?", cashOrder));

        // 独立夹具：未出库对公已核销单全额 DAMAGE_REFUND -> 不入库，释放全部 locked_qty
        jdbcTemplate.update("""
                UPDATE biz_warehouse_stock
                   SET physical_qty = 100, locked_qty = 0, available_qty = 100, scrap_qty = 0
                 WHERE warehouse_id = ? AND sku_id = ?
                """, WH_DEFAULT, SKU);
        long offlineOrder = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 2);
        long offlineItem = orderItemId(offlineOrder, "NORMAL");
        Map<String, Object> locked = stockRow(WH_DEFAULT, SKU);
        assertEquals(2, intField(locked, "locked_qty"));
        assertEquals(100, intField(locked, "physical_qty"));
        assertEquals(98, intField(locked, "available_qty"));

        HttpResponse<String> submitted = submitReturn(ownerToken, offlineOrder, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-unshipped-full.jpg"), returnItemsJson(offlineItem, 2));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());
        HttpResponse<String> settled = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, settled.statusCode(), settled.body());
        assertEquals("COMPLETED", parse(settled.body()).path("data").path("status").asText());

        Map<String, Object> after = stockRow(WH_DEFAULT, SKU);
        assertEquals(100, intField(after, "physical_qty"), "未出库仅退款不得虚增物理库存");
        assertEquals(0, intField(after, "locked_qty"), "全单退清必须释放全部剩余锁库");
        assertEquals(100, intField(after, "available_qty"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_stock_log WHERE log_type IN ('RETURN_GOOD_IN','RETURN_SCRAP_IN')"));
        assertEquals("REFUNDED", orderStatus(offlineOrder));
    }

    @Test
    void inflightReturnBlocksPickingAndShippingAndPartialRefundShipsRemainingQty() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String whToken = loginAndGetToken("13900009680");

        long orderId = createPaidOrderViaWechat(ownerToken, 5, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");

        // PAID_WAIT_PICK 存在 PENDING 在途售后 → 禁止开始配货
        HttpResponse<String> first = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-inflight.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, first.statusCode(), first.body());
        long firstReturnId = parse(first.body()).path("data").path("id").asLong();
        HttpResponse<String> pickingBlocked = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(409, pickingBlocked.statusCode(), pickingBlocked.body());
        assertEquals("ORDER_409_001", parse(pickingBlocked.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));

        // 撤回后允许开始配货 → PICKING
        assertEquals(200, postEmpty("/api/v1/store/returns/" + firstReturnId + "/cancel", ownerToken).statusCode());
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken).statusCode());
        assertEquals("PICKING", orderStatus(orderId));

        // PICKING 期间存在 PENDING 在途售后 → 禁止出库
        HttpResponse<String> second = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-inflight2.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, second.statusCode(), second.body());
        long secondReturnId = parse(second.body()).path("data").path("id").asLong();
        // 同操作人已 PICKING 时重复 start-picking 仍幂等返回（在途退货校验不破坏幂等）
        HttpResponse<String> pickingAgain = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(200, pickingAgain.statusCode(), pickingAgain.body());
        assertEquals("PICKING", parse(pickingAgain.body()).path("data").path("status").asText());
        HttpResponse<String> shipBlocked = postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", whToken);
        assertEquals(409, shipBlocked.statusCode(), shipBlocked.body());
        assertEquals("ORDER_409_001", parse(shipBlocked.body()).path("code").asText());

        // 破损仅退款完成：释放 1 箱锁定库存（locked 5 -> 4），订单保持 PICKING
        stubWechatRefundSuccess("RF-PART-SHIP-001", 5000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, secondReturnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());
        assertEquals("PICKING", orderStatus(orderId));
        assertEquals(4, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(6, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));

        // 出库仅扣减剩余可发数量 qty - refunded_qty = 4（physical 10 -> 6, locked 0, available 6）
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", whToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        assertEquals("SHIPPED", orderStatus(orderId));
        Map<String, Object> stock = stockRow(WH_DEFAULT, SKU);
        assertEquals(6, intField(stock, "physical_qty"));
        assertEquals(0, intField(stock, "locked_qty"));
        assertEquals(6, intField(stock, "available_qty"));
    }

    @Test
    void retryRefundConvergesOldFailedWhenGatewayQueryReportsSuccessWithoutNewRefund() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-converge.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        String returnNo = parse(submitted.body()).path("data").path("returnNo").asText();

        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-FAIL-C\",\"out_refund_no\":\"" + returnNo
                        + ":R\",\"status\":\"ABNORMAL\",\"amount\":{\"total\":2000,\"refund\":1000}}");
        assertEquals(200, approveReturn(adminToken, returnId).statusCode());
        assertEquals("FAILED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE return_id = ?", String.class, returnId));

        // 渠道查单显示旧尝试实际已成功：直接收敛旧 FAILED 行为 SUCCESS，不再发新退款请求
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + returnNo + ":R", 200,
                "{\"refund_id\":\"RF-OLD-SUCCESS\",\"out_refund_no\":\"" + returnNo
                        + ":R\",\"status\":\"SUCCESS\",\"success_time\":\"2027-01-01T11:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":1000}}");
        HttpResponse<String> retry = postJson("/api/v1/admin/returns/" + returnId + "/retry-refund", "{}",
                financeToken);
        assertEquals(200, retry.statusCode(), retry.body());
        assertEquals("COMPLETED", parse(retry.body()).path("data").path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_refund_record WHERE return_id = ?", returnId));
        Map<String, Object> refund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE return_id = ?", returnId);
        assertEquals("SUCCESS", refund.get("status"));
        assertEquals("RF-OLD-SUCCESS", refund.get("third_refund_id"));
        assertEquals("SUCCESS", paymentStatus(paymentId));
        assertMoney("10.00", dec("SELECT refunded_amount FROM biz_payment_record WHERE id = ?", paymentId));
        assertEquals(0, PaymentTestEnvironment.wireMock().findAll(WireMock.postRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds"))).size(),
                "查单确认已成功时绝不发起新退款请求");
    }

    @Test
    void failedOnlineAfterSaleRefundRetryQueriesOldAttemptThenCreatesNewAttempt() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long paymentId = paymentIdOf(orderId);
        String paymentNo = jdbcTemplate.queryForObject(
                "SELECT payment_no FROM biz_payment_record WHERE id = ?", String.class, paymentId);
        long itemId = orderItemId(orderId, "NORMAL");
        long returnId = 0;
        String returnNo;

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-refund-failed.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        returnId = parse(submitted.body()).path("data").path("id").asLong();
        returnNo = parse(submitted.body()).path("data").path("returnNo").asText();

        // 首次退款：渠道返回 ABNORMAL → 本地退款单 FAILED，退货单保持 APPROVED 等待受控重试
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-FAIL-001\",\"out_refund_no\":\"" + returnNo
                        + ":R\",\"status\":\"ABNORMAL\",\"amount\":{\"total\":2000,\"refund\":1000}}");
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());
        Map<String, Object> failedRefund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE return_id = ?", returnId);
        assertEquals("FAILED", failedRefund.get("status"));
        assertEquals(returnNo + ":R", failedRefund.get("out_refund_no"));
        assertEquals("refund:" + returnId + ":ORIGINAL", failedRefund.get("idempotent_key"));
        long failedRefundId = ((Number) failedRefund.get("id")).longValue();

        // 财务受控重试：先查旧 FAILED 单（404 NOT_FOUND）→ 派生 :R2 新尝试并成功；旧 FAILED 行保留审计
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + returnNo + ":R", 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-RETRY-002\",\"out_refund_no\":\"" + returnNo
                        + ":R2\",\"status\":\"SUCCESS\",\"success_time\":\"2027-01-01T10:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":1000}}");

        HttpResponse<String> retry = postJson("/api/v1/admin/returns/" + returnId + "/retry-refund", "{}",
                financeToken);
        assertEquals(200, retry.statusCode(), retry.body());
        assertEquals("COMPLETED", parse(retry.body()).path("data").path("status").asText());

        List<Map<String, Object>> refunds = jdbcTemplate.queryForList(
                "SELECT * FROM biz_refund_record WHERE return_id = ? ORDER BY id ASC", returnId);
        assertEquals(2, refunds.size(), "旧 FAILED 行保留 + 新尝试行");
        Map<String, Object> oldRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE id = ?", failedRefundId);
        assertEquals("FAILED", oldRow.get("status"));
        assertEquals(returnNo + ":R", oldRow.get("out_refund_no"));
        Map<String, Object> newRow = refunds.stream()
                .filter(r -> !((Number) r.get("id")).equals(failedRefundId)).findFirst().orElseThrow();
        assertEquals("SUCCESS", newRow.get("status"));
        assertEquals(returnNo + ":R2", newRow.get("out_refund_no"));
        assertEquals("refund:" + returnId + ":ORIGINAL:2", newRow.get("idempotent_key"));
        assertMoney("10.00", (BigDecimal) newRow.get("refund_amount"));
        assertEquals(paymentId, ((Number) newRow.get("payment_id")).longValue());
        assertEquals("SUCCESS", paymentStatus(paymentId));
        assertMoney("10.00", dec("SELECT refunded_amount FROM biz_payment_record WHERE id = ?", paymentId));
        assertMoney("10.00", dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId));

        // 查询旧单 + 新尝试退款请求均真实发出
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(WireMock.getRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds/" + returnNo + ":R"))).size());
        var refundPosts = PaymentTestEnvironment.wireMock().findAll(WireMock.postRequestedFor(
                WireMock.urlPathEqualTo("/v3/refund/domestic/refunds")));
        assertEquals(1, refundPosts.size());
        assertEquals(returnNo + ":R2", parse(refundPosts.get(0).getBodyAsString()).path("out_refund_no").asText());
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT complete_time FROM biz_return_order WHERE id = ?", LocalDateTime.class, returnId));
    }
}
