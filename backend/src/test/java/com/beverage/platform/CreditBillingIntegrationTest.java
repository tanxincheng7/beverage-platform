package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.CreditOrderSpi;

/**
 * 验收场景 3：月结切账（shipped_at 归属自然月）与到期日计算（次月 repay_day_of_month，不足取月末）、
 * onOrderShipped 幂等（重复通知不重复扣减额度/不重复归集账单）。
 */
class CreditBillingIntegrationTest extends CreditIntegrationTestSupport {

    @Autowired
    private CreditOrderSpi creditOrderSpi;

    @Test
    void shippedAtMonthBillingDueDateAndIdempotency() {
        seedCreditBase();
        long accountId = 9003;
        seedCreditAccount(accountId, STORE, "500.00", "0.00", "150.00", "NORMAL", 0, 0);
        long orderA = 71001;
        long orderB = 71002;
        seedShippedCreditOrder(orderA, STORE, OWNER, "ORD-CREDIT-A", "100.00");
        seedShippedCreditOrder(orderB, STORE, OWNER, "ORD-CREDIT-B", "50.00");

        // 2027-01-28 出库 → 账单归属 2027-01，到期日次月 15 号 2027-02-15
        LocalDateTime shippedA = LocalDateTime.of(2027, 1, 28, 10, 0);
        creditOrderSpi.onOrderShipped(orderA, STORE, bd("100.00"), shippedA);
        Long billJan = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_credit_bill WHERE account_id = ? AND bill_month = '2027-01'", Long.class, accountId);
        assertEquals("2027-02-15", jdbcTemplate.queryForObject(
                "SELECT DATE_FORMAT(due_date, '%Y-%m-%d') FROM biz_credit_bill WHERE id = ?", String.class, billJan));
        assertMoney("100.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billJan));
        assertMoney("100.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = ?", billJan));
        assertMoney("100.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("50.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("350.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(billJan, jdbcTemplate.queryForObject(
                "SELECT bill_id FROM biz_order WHERE id = ?", Long.class, orderA));
        assertEquals("2027-01", jdbcTemplate.queryForObject(
                "SELECT bill_month FROM biz_order WHERE id = ?", String.class, orderA));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_bill_order WHERE bill_id = ? AND order_id = ? "
                + "AND is_paid_off = 0", billJan, orderA));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ? AND biz_type = 'CREDIT_SHIP_DEDUCT' "
                + "AND idempotent_key = ?", orderA, "credit:ship:" + orderA));

        // onOrderShipped 幂等：重复调用不重复扣减/不重复累加账单
        creditOrderSpi.onOrderShipped(orderA, STORE, bd("100.00"), shippedA);
        creditOrderSpi.onOrderShipped(orderA, STORE, bd("100.00"), shippedA);
        assertMoney("100.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billJan));
        assertMoney("100.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("50.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_bill_order WHERE order_id = ?", orderA));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ?", orderA));

        // 2026-12-31 出库 → 账单归属 2026-12，到期日 2027-01-15
        creditOrderSpi.onOrderShipped(orderB, STORE, bd("50.00"),
                LocalDateTime.of(2026, 12, 31, 23, 30));
        Long billDec = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_credit_bill WHERE account_id = ? AND bill_month = '2026-12'", Long.class, accountId);
        assertEquals("2027-01-15", jdbcTemplate.queryForObject(
                "SELECT DATE_FORMAT(due_date, '%Y-%m-%d') FROM biz_credit_bill WHERE id = ?", String.class, billDec));
        assertMoney("50.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billDec));
        assertMoney("150.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("0.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("350.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(billDec, jdbcTemplate.queryForObject(
                "SELECT bill_id FROM biz_order WHERE id = ?", Long.class, orderB));
    }

    @Test
    void repayDayClipsToMonthEndWhenMonthShorter() {
        seedCreditBase();
        createUser(OTHER_OWNER, OTHER_OWNER_PHONE, "他店老板", null);
        createOwnedStore(OTHER_STORE, OTHER_OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        long accountId = 9004;
        seedCreditAccount(accountId, OTHER_STORE, "100.00", "0.00", "20.00", "NORMAL", 0, 0);
        long orderId = 71003;
        seedShippedCreditOrder(orderId, OTHER_STORE, OTHER_OWNER, "ORD-CREDIT-C", "20.00");
        jdbcTemplate.update("UPDATE sys_config SET config_value = '31' WHERE config_key = 'repay_day_of_month'");
        try {
            creditOrderSpi.onOrderShipped(orderId, OTHER_STORE, bd("20.00"), LocalDateTime.of(2027, 1, 5, 9, 0));
            assertEquals("2027-02-28", jdbcTemplate.queryForObject("""
                    SELECT DATE_FORMAT(b.due_date, '%Y-%m-%d')
                      FROM biz_credit_bill b JOIN biz_credit_bill_order bo ON bo.bill_id = b.id
                     WHERE bo.order_id = ?
                    """, String.class, orderId));
        } finally {
            jdbcTemplate.update("UPDATE sys_config SET config_value = '15' WHERE config_key = 'repay_day_of_month'");
        }
    }
}
