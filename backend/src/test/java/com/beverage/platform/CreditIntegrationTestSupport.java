package com.beverage.platform;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Sprint 2 Task 2.1 credit 集成测试支撑：复用 PaymentIntegrationTestSupport（门店 9301 / OWNER 9681 / 仓管 9680 /
 * SKU 8500），每用例自动清理 credit/prepay 表（见 OrderIntegrationTestSupport.cleanCreditFixtures）。
 */
public abstract class CreditIntegrationTestSupport extends PaymentIntegrationTestSupport {

    protected static final long FINANCE_USER = 9686;
    protected static final String FINANCE_PHONE = "13900009686";
    protected static final long OTHER_OWNER = 9682;
    protected static final String OTHER_OWNER_PHONE = "13900009682";
    protected static final long OTHER_STORE = 9302;

    protected void seedCreditBase() {
        seedPaymentBase();
        createUser(FINANCE_USER, FINANCE_PHONE, "财务审核员", null, "FINANCE");
    }

    protected String financeToken() throws Exception {
        return loginAndGetToken(FINANCE_PHONE);
    }

    protected long seedCreditAccount(long accountId, long storeId, String total, String used, String frozen,
                                     String status, int manualFrozen, int overdueLocked) {
        BigDecimal t = bd(total);
        BigDecimal u = bd(used);
        BigDecimal f = bd(frozen);
        BigDecimal available = t.subtract(u).subtract(f);
        jdbcTemplate.update("""
                INSERT INTO biz_credit_account
                    (id, account_no, store_id, total_credit, used_amount, frozen_amount, available_amount,
                     status, manual_frozen, overdue_locked, version, create_by, update_by, deleted)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, 0)
                """, accountId, "CA" + accountId, storeId, t, u, f, available, status, manualFrozen, overdueLocked,
                OWNER, OWNER);
        return accountId;
    }

    protected long seedShippedCreditOrder(long orderId, long storeId, long userId, String orderNo, String amount) {
        jdbcTemplate.update("""
                INSERT INTO biz_order
                    (id, order_no, source, store_id, user_id, status, settlement_type, pay_channel,
                     total_amount, paid_amount, version, shipped_time, deleted)
                VALUES (?, ?, 'SELF', ?, ?, 'SHIPPED', 'CREDIT', 'CREDIT', ?, ?, 0, NOW(), 0)
                """, orderId, orderNo, storeId, userId, bd(amount), bd(amount));
        return orderId;
    }

    protected long seedBill(long billId, long accountId, long storeId, String billMonth, LocalDate dueDate,
                            String total, String paid, String unpaid, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill
                    (id, bill_no, account_id, store_id, bill_month, due_date, total_amount, paid_amount,
                     unpaid_amount, status, overdue_flag, version, deleted)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0)
                """, billId, "BILL" + billId, accountId, storeId, billMonth, dueDate, bd(total), bd(paid),
                bd(unpaid), status);
        return billId;
    }

    protected void seedBillOrder(long id, long billId, long orderId, long storeId, String amount) {
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill_order
                    (id, bill_id, order_id, order_no, store_id, amount, is_paid_off)
                VALUES (?, ?, ?, ?, ?, ?, 0)
                """, id, billId, orderId, "ORD" + orderId, storeId, bd(amount));
    }

    protected int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    protected BigDecimal dec(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
    }

    protected static void assertMoney(String expected, BigDecimal actual) {
        org.junit.jupiter.api.Assertions.assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "amount expected " + expected + " but was " + actual);
    }
}
