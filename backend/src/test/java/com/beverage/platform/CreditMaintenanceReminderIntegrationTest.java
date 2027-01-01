package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;

/**
 * 验收场景 7：每日逾期扫描（统一 SQL DATE_ADD(due_date, grace) &lt; CURDATE()，保留 manual_frozen）
 * 与每日催收提醒（T-3 / T-0 / OVERDUE 同时提醒门店老板 + 归属业务员，biz_notify_log 唯一键幂等、手机号脱敏）。
 */
class CreditMaintenanceReminderIntegrationTest extends CreditIntegrationTestSupport {

    private static final long SALESMAN = 9684;
    private static final long ACCOUNT_ID = 9008;

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    private void seedBillWithDueExpr(long id, String billNo, String billMonth, String dueExpr, String amount) {
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill
                    (id, bill_no, account_id, store_id, bill_month, due_date, total_amount, paid_amount,
                     unpaid_amount, status, overdue_flag, version, deleted)
                VALUES (?, ?, ?, ?, ?, %s, ?, 0.00, ?, 'WAIT_REPAYMENT', 0, 0, 0)
                """.formatted(dueExpr), id, billNo, ACCOUNT_ID, STORE, billMonth, bd(amount), bd(amount));
    }

    @Test
    void dailyOverdueScanAndRemindersAreIdempotentAndMaskPhones() throws Exception {
        seedCreditBase();
        createUser(SALESMAN, "13900009684", "归属业务员", null, "SALESMAN");
        jdbcTemplate.update("UPDATE biz_store SET salesman_id = ? WHERE id = ?", SALESMAN, STORE);
        // 人工冻结中的账户：逾期扫描置 OVERDUE_LOCKED 时必须保留 manual_frozen=1
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "140.00", "0.00", "FROZEN", 1, 0);
        // 宽限期 3 天：T-3 / T-0 / 逾期（due-10 天）；边界 due-3 天 DATE_ADD = CURDATE() 不算逾期
        seedBillWithDueExpr(8501L, "BILL8501", "2027-01", "DATE_ADD(CURDATE(), INTERVAL 3 DAY)", "30.00");
        seedBillWithDueExpr(8502L, "BILL8502", "2026-12", "CURDATE()", "50.00");
        seedBillWithDueExpr(8503L, "BILL8503", "2026-10", "DATE_SUB(CURDATE(), INTERVAL 10 DAY)", "50.00");
        seedBillWithDueExpr(8504L, "BILL8504", "2026-11", "DATE_SUB(CURDATE(), INTERVAL 3 DAY)", "10.00");
        String dbDate = jdbcTemplate.queryForObject("SELECT DATE_FORMAT(CURDATE(), '%Y-%m-%d')", String.class);

        assertTrue(scheduler.runCreditRepayRemind());
        assertEquals(6, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT' "
                + "AND template_code IN ('CREDIT_REMIND_T3','CREDIT_REMIND_T0','CREDIT_REMIND_OVERDUE')"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?",
                "credit:remind:8501:T-3:" + dbDate));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?",
                "credit:remind:8501:T-3:" + dbDate + ":SALESMAN"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?",
                "credit:remind:8502:T-0:" + dbDate));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ?",
                "credit:remind:8503:OVERDUE:" + dbDate + ":SALESMAN"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key LIKE 'credit:remind:8504:%'"));
        assertEquals(3, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT' "
                + "AND template_code LIKE 'CREDIT_REMIND%' AND receiver_type = 'STORE_OWNER'"));
        assertEquals(3, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT' "
                + "AND template_code LIKE 'CREDIT_REMIND%' AND receiver_type = 'SALESMAN'"));
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT channel, status, receiver_phone_mask, content FROM biz_notify_log WHERE template_code LIKE 'CREDIT_REMIND%'");
        for (Map<String, Object> row : rows) {
            assertEquals("IN_APP", row.get("channel"));
            assertEquals("PENDING", row.get("status"));
            String mask = (String) row.get("receiver_phone_mask");
            assertNotNull(mask);
            assertTrue(mask.contains("****"), "手机号必须脱敏: " + mask);
            assertFalse(mask.contains("13900009681") || mask.contains("13900009684"));
            String content = (String) row.get("content");
            assertFalse(content.contains("13900009681") || content.contains("13900009684"),
                    "通知内容不得包含明文手机号");
        }
        // 重复执行不重复提醒
        assertTrue(scheduler.runCreditRepayRemind());
        assertEquals(6, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT' "
                + "AND template_code LIKE 'CREDIT_REMIND%'"));

        // 逾期扫描：标记逾期账单 + 锁定账户（保留 manual_frozen） + 提醒老板/业务员（幂等）
        assertTrue(scheduler.runCreditOverdueScan());
        assertEquals("OVERDUE_LOCKED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_account WHERE id = ?", String.class, ACCOUNT_ID));
        assertEquals(1, count("SELECT overdue_locked FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(1, count("SELECT manual_frozen FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(1, count("SELECT overdue_flag FROM biz_credit_bill WHERE id = 8503"));
        assertEquals(0, count("SELECT overdue_flag FROM biz_credit_bill WHERE id = 8504"));
        assertEquals(0, count("SELECT overdue_flag FROM biz_credit_bill WHERE id = 8501"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ? "
                + "AND template_code = 'CREDIT_OVERDUE_LOCKED' AND receiver_type = 'STORE_OWNER'",
                "credit:overdue:" + ACCOUNT_ID + ":" + dbDate));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE idempotent_key = ? "
                + "AND template_code = 'CREDIT_OVERDUE_LOCKED' AND receiver_type = 'SALESMAN'",
                "credit:overdue:" + ACCOUNT_ID + ":" + dbDate + ":SALESMAN"));
        assertEquals(8, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT'"));
        // 再次扫描幂等：账户已锁定不重复通知
        assertTrue(scheduler.runCreditOverdueScan());
        assertEquals(8, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT'"));
    }
}
