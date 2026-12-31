package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1：授信账户管理 + 状态投影（manual_frozen + overdue_locked -> OVERDUE_LOCKED / FROZEN / NORMAL）
 * + 只增账本 + 财务角色门禁 + 逾期结清只解封 OVERDUE_LOCKED 不覆盖人工 FROZEN。
 */
class CreditAccountAdminProjectionIntegrationTest extends CreditIntegrationTestSupport {

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    @Test
    void accountOpenAdjustFreezeOverdueAndUnlockPreservesManualFrozen() throws Exception {
        seedCreditBase();
        String financeToken = financeToken();
        String ownerToken = loginAndGetToken("13900009681");
        String warehouseToken = loginAndGetToken("13900009680");

        // 非 FINANCE/SUPER_ADMIN 角色 → 403 AUTH_403_001
        HttpResponse<String> denied = postJson("/api/v1/admin/credit/accounts",
                "{\"storeId\":9301,\"totalCredit\":\"100.00\"}", warehouseToken);
        assertEquals(403, denied.statusCode(), denied.body());
        assertEquals("AUTH_403_001", parse(denied.body()).path("code").asText());

        // 开户：初始额度 100.00 可用 100.00，写 CREDIT_ADJUST 账本；重复开户幂等返回同一账户
        HttpResponse<String> opened = postJson("/api/v1/admin/credit/accounts",
                "{\"storeId\":9301,\"totalCredit\":\"100.00\",\"remark\":\"首次授信\"}", financeToken);
        assertEquals(200, opened.statusCode(), opened.body());
        JsonNode acc = parse(opened.body()).path("data");
        long accountId = acc.path("id").asLong();
        assertTrue(accountId > 0);
        assertEquals("NORMAL", acc.path("status").asText());
        assertEquals("100.00", acc.path("totalCredit").asText());
        assertEquals("100.00", acc.path("availableAmount").asText());
        assertEquals(false, acc.path("manualFrozen").asBoolean());
        assertEquals(false, acc.path("overdueLocked").asBoolean());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE account_id = ? AND biz_type = 'CREDIT_ADJUST' "
                + "AND idempotent_key = ? AND change_amount = 100.00", accountId, "credit:adjust:open:" + accountId));

        HttpResponse<String> reopened = postJson("/api/v1/admin/credit/accounts",
                "{\"storeId\":9301,\"totalCredit\":\"999.00\"}", financeToken);
        assertEquals(200, reopened.statusCode(), reopened.body());
        assertEquals(accountId, parse(reopened.body()).path("data").path("id").asLong());
        assertEquals("100.00", parse(reopened.body()).path("data").path("totalCredit").asText());

        // 调额 100 -> 150：写 CREDIT_ADJUST 账本 +50；同 requestNo 幂等不重复记账
        HttpResponse<String> adjusted = postJson("/api/v1/admin/credit/accounts/9301/adjust-limit",
                "{\"totalCredit\":\"150.00\",\"requestNo\":\"ADJ-001\",\"remark\":\"上调额度\"}", financeToken);
        assertEquals(200, adjusted.statusCode(), adjusted.body());
        assertEquals("150.00", parse(adjusted.body()).path("data").path("totalCredit").asText());
        assertEquals("150.00", parse(adjusted.body()).path("data").path("availableAmount").asText());
        HttpResponse<String> replayAdjust = postJson("/api/v1/admin/credit/accounts/9301/adjust-limit",
                "{\"totalCredit\":\"150.00\",\"requestNo\":\"ADJ-001\"}", financeToken);
        assertEquals(200, replayAdjust.statusCode(), replayAdjust.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE idempotent_key = 'credit:adjust:ADJ-001' "
                + "AND change_amount = 50.00"));
        // requestNo 命名空间保护：含冒号（如 open:{id}）等非法字符直接 400
        HttpResponse<String> badRequestNo = postJson("/api/v1/admin/credit/accounts/9301/adjust-limit",
                "{\"totalCredit\":\"150.00\",\"requestNo\":\"open:" + accountId + "\"}", financeToken);
        assertEquals(400, badRequestNo.statusCode(), badRequestNo.body());
        assertEquals("COMMON_400_001", parse(badRequestNo.body()).path("code").asText());

        // 模拟已出库欠款 10.00（账单逾期）后调额低于已用+冻结 → 409 CREDIT_409_003
        jdbcTemplate.update("UPDATE biz_credit_account SET used_amount = 10.00, available_amount = 140.00 WHERE id = ?",
                accountId);
        HttpResponse<String> tooLow = postJson("/api/v1/admin/credit/accounts/9301/adjust-limit",
                "{\"totalCredit\":\"5.00\",\"requestNo\":\"ADJ-LOW\"}", financeToken);
        assertEquals(409, tooLow.statusCode(), tooLow.body());
        assertEquals("CREDIT_409_003", parse(tooLow.body()).path("code").asText());

        // 人工冻结 → FROZEN（manual_frozen=1）
        HttpResponse<String> frozen = postJson("/api/v1/admin/credit/accounts/9301/freeze",
                "{\"reason\":\"风控人工冻结\"}", financeToken);
        assertEquals(200, frozen.statusCode(), frozen.body());
        assertEquals("FROZEN", parse(frozen.body()).path("data").path("status").asText());
        assertEquals(true, parse(frozen.body()).path("data").path("manualFrozen").asBoolean());

        // 写入逾期未结账单，触发每日逾期扫描：状态投影为 OVERDUE_LOCKED 且保留 manual_frozen=1
        seedBill(8001L, accountId, STORE, "2026-11", LocalDate.now().minusDays(10),
                "10.00", "0.00", "10.00", "WAIT_REPAYMENT");
        assertTrue(scheduler.runCreditOverdueScan());
        assertEquals("OVERDUE_LOCKED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_account WHERE id = ?", String.class, accountId));
        assertEquals(1, count("SELECT manual_frozen FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(1, count("SELECT overdue_locked FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(1, count("SELECT overdue_flag FROM biz_credit_bill WHERE id = 8001"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_notify_log WHERE biz_type = 'CREDIT' "
                + "AND biz_id = ? AND template_code = 'CREDIT_OVERDUE_LOCKED' AND receiver_type = 'STORE_OWNER'",
                accountId));

        // 线下还款结清逾期账单：只解封 OVERDUE_LOCKED → 因 manual_frozen=1 恢复 FROZEN，不覆盖人工冻结
        HttpResponse<String> submitted = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"10.00\",\"requestNo\":\"OFF-UNLOCK-1\",\"receiptUrls\":[\"https://example.com/r1.jpg\"]}",
                ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long repaymentId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                "{\"remark\":\"核对到账\"}", financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode rep = parse(approved.body()).path("data");
        assertEquals("SUCCESS", rep.path("status").asText());
        assertEquals("10.00", rep.path("allocatedAmount").asText());
        assertEquals("0.00", rep.path("surplusAmount").asText());
        assertEquals("FROZEN", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_account WHERE id = ?", String.class, accountId));
        assertEquals(0, count("SELECT overdue_locked FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals(1, count("SELECT manual_frozen FROM biz_credit_account WHERE id = ?", accountId));
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8001", String.class));
        assertEquals(1, com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder.events().size());

        // 人工解冻后恢复 NORMAL
        HttpResponse<String> unfrozen = postJson("/api/v1/admin/credit/accounts/9301/unfreeze",
                "{\"reason\":\"风控解除\"}", financeToken);
        assertEquals(200, unfrozen.statusCode(), unfrozen.body());
        assertEquals("NORMAL", parse(unfrozen.body()).path("data").path("status").asText());
        assertEquals(false, parse(unfrozen.body()).path("data").path("manualFrozen").asBoolean());
        assertNotNull(parse(unfrozen.body()).path("data").path("updateTime").asText());
    }
}
