package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.YearMonth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.CreditOrderSpi;

import tools.jackson.databind.JsonNode;

/**
 * Kimi 红队 MAJOR 回归：当月账单提前结清后，同月后续赊销出库单可追加进已 SETTLED 账单
 * （到期日未到 due_date >= CURDATE()），账单回落 PART_PAID/WAIT_REPAYMENT、清空 settled_time，
 * 旧订单 is_paid_off 与佣金流水不受影响；已过期账单仍拒绝追加。
 */
class CreditBillAppendAfterSettledIntegrationTest extends CreditIntegrationTestSupport {

    private static final long ACCOUNT_ID = 9005L;

    @Autowired
    private CreditOrderSpi creditOrderSpi;

    private long submitAndApproveOffline(String ownerToken, String financeToken, String amount, String requestNo)
            throws Exception {
        HttpResponse<String> submitted = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"" + amount + "\",\"requestNo\":\"" + requestNo + "\","
                        + "\"receiptUrls\":[\"https://example.com/receipt.jpg\"],\"remark\":\"对公转账\"}", ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long repaymentId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                "{\"remark\":\"核对到账\"}", financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        return repaymentId;
    }

    @Test
    void currentMonthSettledBillAcceptsNewShippedOrderAndRevertsStatusWithoutTouchingOldOrders() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "0.00", "200.00", "NORMAL", 0, 0);
        long orderA = 71031L;
        long orderB = 71032L;
        long orderC = 71033L;
        seedShippedCreditOrder(orderA, STORE, OWNER, "ORD-APPEND-A", "100.00");
        seedShippedCreditOrder(orderB, STORE, OWNER, "ORD-APPEND-B", "50.00");
        seedShippedCreditOrder(orderC, STORE, OWNER, "ORD-APPEND-C", "20.00");
        LocalDateTime now = LocalDateTime.now();
        String billMonth = YearMonth.from(now).toString();

        creditOrderSpi.onOrderShipped(orderA, STORE, bd("100.00"), now);
        long billId = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_credit_bill WHERE account_id = ? AND bill_month = ?",
                Long.class, ACCOUNT_ID, billMonth);
        assertEquals("WAIT_REPAYMENT", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = ?", String.class, billId));
        // 旧订单佣金流水（已解锁可用）作为不受影响的对照
        jdbcTemplate.update("""
                INSERT INTO biz_dist_commission_ledger
                    (id, user_id, order_id, order_no, store_id, buyer_user_id, level, entry_type, rule_type,
                     base_amount, commission_amount, clawback_policy, status, after_sale_expire_at, remark,
                     idempotent_key)
                VALUES (89001, 9688, ?, 'ORD-APPEND-A', ?, ?, 1, 'EARN', 'FIXED_PER_ORDER', 1.00, 10.00,
                        'PROPORTIONAL', 'AVAILABLE', NOW(), '旧订单佣金', 'seed:earn:append:89001')
                """, orderA, STORE, OWNER);

        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        submitAndApproveOffline(ownerToken, financeToken, "100.00", "APPEND-REPAY-1");
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = ?", String.class, billId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT settled_time FROM biz_credit_bill WHERE id = ?", LocalDateTime.class, billId));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = ?", orderA));

        // 同月第二笔赊销出库（due_date 为次月 15 日 >= 今天）：追加成功，状态回落 PART_PAID
        creditOrderSpi.onOrderShipped(orderB, STORE, bd("50.00"), now);
        assertEquals("PART_PAID", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = ?", String.class, billId));
        assertMoney("150.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billId));
        assertMoney("100.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = ?", billId));
        assertMoney("50.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = ?", billId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT settled_time FROM biz_credit_bill WHERE id = ?", LocalDateTime.class, billId));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = ?", orderA),
                "此前已结清订单 is_paid_off 绝不动");
        assertEquals(0, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = ?", orderB));
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 89001", String.class));
        assertMoney("10.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger WHERE id = 89001"));
        assertEquals(billId, jdbcTemplate.queryForObject(
                "SELECT bill_id FROM biz_order WHERE id = ?", Long.class, orderB));
        assertMoney("50.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("50.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));

        // 已过期（due_date < CURDATE()）的 SETTLED 账单禁止追加：抛 CREDIT_409_004 且库存扣减/账单金额全部回滚
        jdbcTemplate.update("""
                UPDATE biz_credit_bill
                   SET status = 'SETTLED', paid_amount = total_amount, unpaid_amount = 0.00,
                       settled_time = NOW(), due_date = DATE_SUB(CURDATE(), INTERVAL 1 DAY)
                 WHERE id = ?
                """, billId);
        BizException expired = assertThrows(BizException.class,
                () -> creditOrderSpi.onOrderShipped(orderC, STORE, bd("20.00"), now));
        assertEquals("CREDIT_409_004", expired.getErrorCode().code());
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = ?", String.class, billId));
        assertMoney("150.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billId));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = ?", billId));
        assertMoney("50.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("50.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_bill_order WHERE order_id = ?", orderC));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ?", orderC));
    }
}
