package com.beverage.platform;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.job.reconcile.ReconcileReportVo;
import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;
import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import tools.jackson.databind.JsonNode;

/**
 * 每日只读资金/库存守恒巡检集成测试：
 * 1) 正常数据（含已解锁/冲销/PAYOUT/负余额佣金等合法口径）全 0 异常、不触发告警；
 * 2) 篡改授信与库存守恒后准确捕获条数并调用告警 Webhook（内容不含任何密钥/手机号）；
 * 3) Webhook 失败不中断巡检；MANUAL_REFUND/REFUNDING 超 24h/迟到退款重试耗尽悬挂计数准确。
 */
class ReconciliationIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final String ALERT_PATH = "/ops-reconcile-webhook";
    private static final long FINANCE_ID = 9175L;
    private static final String FINANCE_PHONE = "13900009175";
    private static final long SUPER_ID = 9176L;
    private static final String SUPER_PHONE = "13900009176";
    private static final long ADMIN_ID = 9177L;
    private static final String ADMIN_PHONE = "13900009177";
    private static final long SALESMAN_ID = 9178L;
    private static final String SALESMAN_PHONE = "13900009178";

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    @AfterEach
    void cleanupReconcileFixtures() {
        jdbcTemplate.update("DELETE FROM biz_warehouse_stock WHERE id = 7101");
        jdbcTemplate.update("DELETE FROM biz_refund_record WHERE id IN (9951, 9952)");
        jdbcTemplate.update("DELETE FROM biz_order WHERE id IN (9961, 9962)");
    }

    private void seedValidInvariants() {
        createUser(FINANCE_ID, FINANCE_PHONE, "巡检财务", null, "FINANCE");
        createUser(SUPER_ID, SUPER_PHONE, "巡检超管", null, "SUPER_ADMIN");
        createUser(ADMIN_ID, ADMIN_PHONE, "巡检管理员", null, "ADMIN");
        createUser(SALESMAN_ID, SALESMAN_PHONE, "巡检业务员", "330000", "SALESMAN");

        // 分仓库存守恒：8 = 10 - 2，且各列非负
        jdbcTemplate.update("""
                INSERT INTO biz_warehouse_stock
                    (id, warehouse_id, sku_id, physical_qty, locked_qty, available_qty, scrap_qty, version)
                VALUES (7101, 7001, 8511, 10, 2, 8, 1, 0)
                """);
        // 授信守恒：700 = 1000 - 200 - 100；未结清账单 unpaid=200 与 used=200 一致
        jdbcTemplate.update("""
                INSERT INTO biz_credit_account
                    (id, account_no, store_id, total_credit, used_amount, frozen_amount, available_amount,
                     status, manual_frozen, overdue_locked, version, deleted)
                VALUES (7501, 'CA-REC-7501', 9251, 1000.00, 200.00, 100.00, 700.00, 'NORMAL', 0, 0, 0, 0)
                """);
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill
                    (id, bill_no, account_id, store_id, bill_month, due_date, total_amount, paid_amount,
                     unpaid_amount, status, overdue_flag, version, deleted)
                VALUES (7601, 'BILL-REC-7601', 7501, 9251, '2026-12', '2027-01-15', 200.00, 0.00, 200.00,
                        'WAIT_REPAYMENT', 0, 0, 0)
                """);

        // 佣金账户合法口径校验：
        // 用户 9141：EARN 100 (WITHDRAWN) + PAYOUT -40 = 60 -> available=60
        seedCommissionAccount(7801L, 9141L, "60.00", "0.00", "40.00");
        seedLedger(7901L, 9141L, "EARN", "100.00", "WITHDRAWN", null);
        seedLedger(7902L, 9141L, "PAYOUT", "-40.00", "PAID", null);
        // 用户 9142：EARN 50 (AVAILABLE) - 提现冻结 30 = 20 -> available=20
        seedCommissionAccount(7802L, 9142L, "20.00", "30.00", "0.00");
        seedLedger(7903L, 9142L, "EARN", "50.00", "AVAILABLE", null);
        // 用户 9143：EARN 100 (AVAILABLE) + REVERSAL -30 = 70
        seedCommissionAccount(7803L, 9143L, "70.00", "0.00", "0.00");
        seedLedger(7904L, 9143L, "EARN", "100.00", "AVAILABLE", null);
        seedLedger(7905L, 9143L, "REVERSAL", "-30.00", "REVERSAL", 7904L);
        // 用户 9144：未解锁 EARN 100 (WAIT_AFTER_SALE) + REVERSAL -100 均不入账 -> available=0
        seedCommissionAccount(7804L, 9144L, "0.00", "0.00", "0.00");
        seedLedger(7906L, 9144L, "EARN", "100.00", "WAIT_AFTER_SALE", null);
        seedLedger(7907L, 9144L, "REVERSAL", "-100.00", "REVERSAL", 7906L);
        // 用户 9145：已打款后追偿形成负余额：100 - 40 - 100 = -40
        seedCommissionAccount(7805L, 9145L, "-40.00", "0.00", "40.00");
        seedLedger(7908L, 9145L, "EARN", "100.00", "WITHDRAWN", null);
        seedLedger(7909L, 9145L, "PAYOUT", "-40.00", "PAID", null);
        seedLedger(7910L, 9145L, "REVERSAL", "-100.00", "REVERSAL", 7908L);
    }

    private void seedCommissionAccount(long id, long userId, String available, String frozen, String withdrawn) {
        jdbcTemplate.update("""
                INSERT INTO biz_commission_account
                    (id, user_id, available_balance, frozen_withdraw_amount, total_withdrawn, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """, id, userId, new java.math.BigDecimal(available), new java.math.BigDecimal(frozen),
                new java.math.BigDecimal(withdrawn));
    }

    private void seedLedger(long id, long userId, String entryType, String amount, String status, Long relatedId) {
        jdbcTemplate.update("""
                INSERT INTO biz_dist_commission_ledger
                    (id, user_id, entry_type, commission_amount, status, related_ledger_id, idempotent_key)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, userId, entryType, new java.math.BigDecimal(amount), status, relatedId,
                "test:reconcile:" + id);
    }

    private void stubAlert(int status) {
        PaymentTestEnvironment.wireMock().stubFor(WireMock.post(WireMock.urlEqualTo(ALERT_PATH))
                .willReturn(WireMock.aResponse().withStatus(status).withBody("{\"errcode\":0}")));
    }

    private List<LoggedRequest> alertRequests() {
        return PaymentTestEnvironment.wireMock().findAll(postRequestedFor(urlEqualTo(ALERT_PATH)));
    }

    @Test
    void cleanDataReturnsZeroAnomaliesAndNoAlertIsSent() throws Exception {
        seedValidInvariants();
        stubAlert(200);
        String superToken = loginAndGetToken(SUPER_PHONE);

        HttpResponse<String> resp = postEmpty("/api/v1/admin/ops/reconcile", superToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(0, data.path("creditAccountConservationAnomalies").asLong());
        assertEquals(0, data.path("creditBillConsistencyAnomalies").asLong());
        assertEquals(0, data.path("stockConservationAnomalies").asLong());
        assertEquals(0, data.path("commissionAccountConsistencyAnomalies").asLong());
        assertEquals(0, data.path("manualRefundPendingCount").asLong());
        assertEquals(0, data.path("refundingOver24hCount").asLong());
        assertEquals(0, data.path("lateRefundRetryExhaustedCount").asLong());
        assertEquals(0, data.path("totalAnomalies").asLong());
        assertFalse(data.path("alertTriggered").asBoolean());
        assertFalse(data.path("alertDelivered").asBoolean());
        assertTrue(data.path("checkedAt").asText().matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        assertEquals(0, alertRequests().size());
    }

    @Test
    void tamperedCreditAndStockAreCaughtAndWebhookAlertHasNoSensitiveData() throws Exception {
        seedValidInvariants();
        stubAlert(200);

        // 人工校验 RBAC：仅 SUPER_ADMIN / FINANCE 可手动触发
        String adminToken = loginAndGetToken(ADMIN_PHONE);
        String salesmanToken = loginAndGetToken(SALESMAN_PHONE);
        String financeToken = loginAndGetToken(FINANCE_PHONE);
        assertEquals(403, postEmpty("/api/v1/admin/ops/reconcile", adminToken).statusCode());
        assertEquals(403, postEmpty("/api/v1/admin/ops/reconcile", salesmanToken).statusCode());
        assertEquals(401, postEmpty("/api/v1/admin/ops/reconcile", null).statusCode());

        // 人为篡改一条授信守恒（差 0.01）与一条库存守恒（available 多 3）
        jdbcTemplate.update("UPDATE biz_credit_account SET available_amount = available_amount - 0.01 WHERE id = 7501");
        jdbcTemplate.update("UPDATE biz_warehouse_stock SET available_qty = available_qty + 3 WHERE id = 7101");

        HttpResponse<String> resp = postEmpty("/api/v1/admin/ops/reconcile", financeToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(1, data.path("creditAccountConservationAnomalies").asLong());
        assertEquals(0, data.path("creditBillConsistencyAnomalies").asLong());
        assertEquals(1, data.path("stockConservationAnomalies").asLong());
        assertEquals(0, data.path("commissionAccountConsistencyAnomalies").asLong());
        assertEquals(0, data.path("manualRefundPendingCount").asLong());
        assertEquals(0, data.path("refundingOver24hCount").asLong());
        assertEquals(0, data.path("lateRefundRetryExhaustedCount").asLong());
        assertEquals(2, data.path("totalAnomalies").asLong());
        assertTrue(data.path("alertTriggered").asBoolean());
        assertTrue(data.path("alertDelivered").asBoolean());

        List<LoggedRequest> requests = alertRequests();
        assertEquals(1, requests.size());
        String body = requests.get(0).getBodyAsString();
        JsonNode alert = jsonMapper.readTree(body);
        assertEquals("text", alert.path("msgtype").asText());
        String content = alert.path("text").path("content").asText();
        assertTrue(content.contains("合计=2"), content);
        assertTrue(content.contains("授信账户守恒异常=1"), content);
        assertTrue(content.contains("分仓库存守恒异常=1"), content);
        String lower = body.toLowerCase();
        assertFalse(lower.contains("secret"));
        assertFalse(lower.contains("password"));
        assertFalse(lower.contains("apiv3"));
        assertFalse(lower.contains("private"));
        assertFalse(lower.contains("token"));
        assertFalse(Pattern.compile("1[3-9]\\d{9}").matcher(body).find(), "告警内容不得包含手机号: " + body);
    }

    @Test
    void webhookFailureDoesNotInterruptReconcileAndHangingCountersAreReported() {
        seedValidInvariants();
        stubAlert(500);

        jdbcTemplate.update("UPDATE biz_warehouse_stock SET available_qty = available_qty + 1 WHERE id = 7101");
        // 悬挂 1：未完结 MANUAL_REFUND 退款单
        jdbcTemplate.update("""
                INSERT INTO biz_refund_record
                    (id, refund_no, payment_id, order_id, order_no, return_id, store_id, biz_type, refund_type,
                     channel, refund_amount, status, idempotent_key)
                VALUES (9951, 'REF-REC-MANUAL', NULL, 9991, 'ORD-REC-M1', NULL, 9251, 'ORDER_CANCEL', 'MANUAL_REFUND',
                        NULL, 5.00, 'PENDING', 'test:reconcile:manual')
                """);
        // 悬挂 2：超过 24 小时未完结 REFUNDING（另插入一条刚创建的用于验证不误报）
        seedOrderRow(9961L, "ORD-REC-OLD", 9251L, 9141L, "REFUNDING", "CASH", "WECHAT_JSAPI",
                "10.00", "0.00", "10.00", "10.00", null);
        jdbcTemplate.update("UPDATE biz_order SET update_time = DATE_SUB(NOW(), INTERVAL 25 HOUR) WHERE id = 9961");
        seedOrderRow(9962L, "ORD-REC-NEW", 9251L, 9141L, "REFUNDING", "CASH", "WECHAT_JSAPI",
                "10.00", "0.00", "10.00", "10.00", null);
        // 悬挂 3：迟到退款重试耗尽（retry_count >= 5 且 FAILED）
        jdbcTemplate.update("""
                INSERT INTO biz_refund_record
                    (id, refund_no, payment_id, order_id, order_no, store_id, biz_type, refund_type,
                     channel, refund_amount, status, retry_count, out_refund_no, idempotent_key)
                VALUES (9952, 'REF-REC-LATE', NULL, 9992, 'ORD-REC-L2', 9251, 'ORDER_CANCEL', 'ORIGINAL',
                        'WECHAT_JSAPI', 5.00, 'FAILED', 5, 'PAY-X:late:6', 'refund:late-pay:9992:6')
                """);

        ReconcileReportVo report = scheduler.reconcileNow();
        assertEquals(1, report.stockConservationAnomalies());
        assertEquals(1, report.manualRefundPendingCount());
        assertEquals(1, report.refundingOver24hCount());
        assertEquals(1, report.lateRefundRetryExhaustedCount());
        assertEquals(4, report.totalAnomalies());
        assertTrue(report.alertTriggered());
        assertFalse(report.alertDelivered(), "Webhook 500 时仅 WARN，不中断巡检且返回未送达");
        assertEquals(1, alertRequests().size());
        assertTrue(scheduler.runReconcile());
    }
}
