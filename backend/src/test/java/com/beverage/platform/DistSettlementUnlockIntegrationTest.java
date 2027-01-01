package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderShippedCommissionEvent;
import com.beverage.platform.common.spi.OrderShippedCommissionItem;
import com.beverage.platform.dist.service.CommissionAccrualService;
import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;
import com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder;

/**
 * 验收场景 4：双向解锁条件（信用账单结清 hook + 售后期满定时任务）：
 * PART_PAID 不解锁；提前 SETTLED 未过售后期 → WAIT_REPAYMENT→WAIT_AFTER_SALE；
 * 已过售后期且无在途退货 → 结清即时 AVAILABLE 入账；在途退货阻断解锁；Job 游标解锁幂等。
 */
class DistSettlementUnlockIntegrationTest extends DistIntegrationTestSupport {

    private static final long ACCOUNT_ID = 9005;

    @Autowired
    private CommissionAccrualService commissionAccrualService;

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    private void seedCommissionRule() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        seedRelation(7010L, 9122L, null, "/", 0, "ACTIVE");
        seedRelation(7011L, 9124L, 7010L, "/7010/", 1, "ACTIVE");
        createGlobalRule(adminToken, "一级按单", 1, "FIXED_PER_ORDER", "10.00", null, "PROPORTIONAL");
    }

    private void shipCreditEvent(long orderId, LocalDateTime expireAt) {
        commissionAccrualService.onOrderShipped(new OrderShippedCommissionEvent(orderId, "ORD-" + orderId, STORE,
                OWNER, 9124L, 9680L, "CREDIT", "CREDIT", bd("100.00"), bd("0.00"), bd("100.00"),
                LocalDateTime.now(), expireAt,
                List.of(new OrderShippedCommissionItem("NORMAL", SKU, "支付饮料", 10, bd("10.00"), bd("100.00")))));
    }

    private long submitAndApproveOffline(String ownerToken, String financeToken, String amount, String requestNo,
                                         long billId) throws Exception {
        HttpResponse<String> submitted = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"" + amount + "\",\"requestNo\":\"" + requestNo + "\","
                        + "\"receiptUrls\":[\"https://example.com/receipt.jpg\"],\"remark\":\"对公转账\"}", ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long repaymentId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                "{\"remark\":\"核对到账\",\"allocations\":[{\"billId\":" + billId + ",\"amount\":\"" + amount + "\"}]}",
                financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        return repaymentId;
    }

    private String ledgerStatus(long orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE order_id = ? AND entry_type = 'EARN'",
                String.class, orderId);
    }

    @Test
    void partPaidDoesNotUnlockAndEarlySettledWaitsAfterSaleThenJobUnlocks() throws Exception {
        seedCommissionRule();
        LocalDateTime expireAt = LocalDateTime.now().plusDays(10).withNano(0);
        seedOrderRow(71011L, "ORD-71011", STORE, OWNER, "SHIPPED", "CREDIT", "CREDIT",
                "100.00", "0.00", "100.00", "100.00", expireAt);
        shipCreditEvent(71011L, expireAt);
        assertEquals("WAIT_REPAYMENT", ledgerStatus(71011L));
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8101L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(91001L, 8101L, 71011L, STORE, "100.00");

        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        submitAndApproveOffline(ownerToken, financeToken, "40.00", "REQ-PART-1", 8101L);
        assertEquals("PART_PAID", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8101", String.class));
        assertEquals(0, TestCreditBillSettledHookRecorder.events().size(), "PART_PAID 不发布结清事件");
        assertEquals("WAIT_REPAYMENT", ledgerStatus(71011L), "PART_PAID 不解锁、状态不变");
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"));

        // 提前结清：账单 SETTLED 但售后期未满 → WAIT_REPAYMENT → WAIT_AFTER_SALE，不入账
        submitAndApproveOffline(ownerToken, financeToken, "60.00", "REQ-PART-2", 8101L);
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8101", String.class));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertEquals("WAIT_AFTER_SALE", ledgerStatus(71011L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"),
                "售后期未满不得入账");

        // 售后期未满，Job 不满足候选条件
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("WAIT_AFTER_SALE", ledgerStatus(71011L));

        // 售后期满但存在在途退货（PENDING）→ 不解锁
        jdbcTemplate.update("UPDATE biz_order SET after_sale_expire_at = DATE_SUB(NOW(), INTERVAL 1 DAY) WHERE id = 71011");
        jdbcTemplate.update("""
                INSERT INTO biz_return_order (id, return_no, order_id, store_id, user_id, return_type, status)
                VALUES (74001, 'RT74001', 71011, ?, ?, 'RETURN_GOODS', 'PENDING')
                """, STORE, OWNER);
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("WAIT_AFTER_SALE", ledgerStatus(71011L));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"));

        // 退货取消（不再在途）→ Job 解锁 AVAILABLE 并原子入账，重复执行幂等
        jdbcTemplate.update("UPDATE biz_return_order SET status = 'CANCELLED' WHERE id = 74001");
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("AVAILABLE", ledgerStatus(71011L));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT available_time FROM biz_dist_commission_ledger WHERE order_id = 71011 AND entry_type = 'EARN'",
                LocalDateTime.class));
        assertMoney("10.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
        assertEquals(true, scheduler.runUnlockCommissions());
        assertMoney("10.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
        assertEquals("AVAILABLE", ledgerStatus(71011L));
    }

    @Test
    void settledBillUnlocksImmediatelyWhenExpiredWithoutInflightAndBlocksWithInflightReturn() throws Exception {
        seedCommissionRule();
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "200.00", "0.00", "NORMAL", 0, 0);
        LocalDateTime past = LocalDateTime.now().minusDays(1).withNano(0);

        // 订单 A：已过售后期且无在途退货 → SETTLED 即时 AVAILABLE 入账
        seedOrderRow(71014L, "ORD-71014", STORE, OWNER, "SHIPPED", "CREDIT", "CREDIT",
                "100.00", "0.00", "100.00", "100.00", past);
        shipCreditEvent(71014L, past);
        seedBill(8102L, ACCOUNT_ID, STORE, "2026-11", LocalDate.of(2026, 12, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(91002L, 8102L, 71014L, STORE, "100.00");

        // 订单 B：已过售后期但存在 PENDING 在途退货 → SETTLED 仅转 WAIT_AFTER_SALE，待退货取消后 Job 解锁
        seedOrderRow(71015L, "ORD-71015", STORE, OWNER, "SHIPPED", "CREDIT", "CREDIT",
                "100.00", "0.00", "100.00", "100.00", past);
        shipCreditEvent(71015L, past);
        jdbcTemplate.update("""
                INSERT INTO biz_return_order (id, return_no, order_id, store_id, user_id, return_type, status)
                VALUES (74002, 'RT74002', 71015, ?, ?, 'RETURN_GOODS', 'PENDING')
                """, STORE, OWNER);
        seedBill(8103L, ACCOUNT_ID, STORE, "2026-12", LocalDate.of(2027, 1, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(91003L, 8103L, 71015L, STORE, "100.00");

        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        submitAndApproveOffline(ownerToken, financeToken, "100.00", "REQ-READY-1", 8102L);
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8102", String.class));
        assertEquals("AVAILABLE", ledgerStatus(71014L));
        assertMoney("10.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));

        submitAndApproveOffline(ownerToken, financeToken, "100.00", "REQ-READY-2", 8103L);
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8103", String.class));
        assertEquals("WAIT_AFTER_SALE", ledgerStatus(71015L), "在途退货阻断即时解锁");
        assertMoney("10.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));

        jdbcTemplate.update("UPDATE biz_return_order SET status = 'CANCELLED' WHERE id = 74002");
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("AVAILABLE", ledgerStatus(71015L));
        assertMoney("20.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
    }
}
