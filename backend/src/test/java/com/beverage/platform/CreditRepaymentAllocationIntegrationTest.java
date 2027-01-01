package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 4/5：部分还款核销（最早到期优先、财务指定顺序、溢缴款转预存款、SETTLED 触发钩子/PART_PAID 不触发）、
 * 并发重复审批仅核销一次、线下回单驳回/幂等、门店 OWNER/STAFF 鉴权与跨店 IDOR 防护。
 */
class CreditRepaymentAllocationIntegrationTest extends CreditIntegrationTestSupport {

    private static final long ACCOUNT_ID = 9005;

    private void seedTwoBills() {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "150.00", "0.00", "NORMAL", 0, 0);
        seedBill(8101L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBill(8102L, ACCOUNT_ID, STORE, "2026-11", LocalDate.of(2026, 12, 15),
                "50.00", "0.00", "50.00", "WAIT_REPAYMENT");
        seedBillOrder(91001L, 8101L, 71011L, STORE, "100.00");
        seedBillOrder(91002L, 8102L, 71012L, STORE, "50.00");
    }

    private long submitOffline(String ownerToken, String amount, String requestNo) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"" + amount + "\",\"requestNo\":\"" + requestNo + "\","
                        + "\"receiptUrls\":[\"https://example.com/receipt.jpg\"],\"remark\":\"对公转账\"}", ownerToken);
        assertEquals(200, resp.statusCode(), resp.body());
        assertEquals("PENDING", parse(resp.body()).path("data").path("status").asText());
        assertTrue(parse(resp.body()).path("data").path("receiptUrls").size() > 0);
        return parse(resp.body()).path("data").path("id").asLong();
    }

    @Test
    void partialRepaymentEarliestDueFirstOverpayToPrepayAndHookOnlyOnSettled() throws Exception {
        seedTwoBills();
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        long repaymentId = submitOffline(ownerToken, "200.00", "REQ-ALLOC-1");

        HttpResponse<String> approved = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                "{\"remark\":\"核对到账\"}", financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode rep = parse(approved.body()).path("data");
        assertEquals("SUCCESS", rep.path("status").asText());
        assertMoney("150.00", bd(rep.path("allocatedAmount").asText()));
        assertMoney("50.00", bd(rep.path("surplusAmount").asText()));
        assertEquals(FINANCE_USER, rep.path("verifyBy").asLong());
        assertTrue(!rep.path("successTime").isNull());
        assertTrue(!rep.path("verifyTime").isNull());

        assertEquals("SETTLED", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8101",
                String.class));
        assertEquals("SETTLED", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8102",
                String.class));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 71011"));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 71012"));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8102"));
        assertMoney("100.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertMoney("50.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8102"));
        assertNotNull(jdbcTemplate.queryForObject("SELECT settled_time FROM biz_credit_bill WHERE id = 8101",
                java.time.LocalDateTime.class));

        assertEquals(2, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ? AND biz_type = 'CREDIT_BILL_REPAY'",
                repaymentId));
        assertMoney("-100.00", dec("SELECT change_amount FROM biz_credit_ledger WHERE idempotent_key = ?",
                "credit:repay:" + repaymentId + ":8101"));
        assertMoney("-50.00", dec("SELECT change_amount FROM biz_credit_ledger WHERE idempotent_key = ?",
                "credit:repay:" + repaymentId + ":8102"));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("1000.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));

        // 溢缴款转预存款
        assertMoney("50.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertMoney("50.00", dec("SELECT total_in FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? AND biz_type = 'RECHARGE' "
                + "AND change_amount = 50.00 AND balance_after = 50.00", "prepay:in:REPAY_OVERPAY:" + repaymentId));

        // 仅 SETTLED 触发 CreditBillSettledHook（两个账单各一次，订单ID正确）
        List<com.beverage.platform.common.spi.CreditBillSettledEvent> events =
                TestCreditBillSettledHookRecorder.events();
        assertEquals(2, events.size());
        assertTrue(events.stream().anyMatch(e -> e.billId().equals(8101L) && e.orderIds().contains(71011L)));
        assertTrue(events.stream().anyMatch(e -> e.billId().equals(8102L) && e.orderIds().contains(71012L)));

        // 重复审批幂等：不重复核销/不重复记账/不重复触发钩子/不重复入预存
        HttpResponse<String> replay = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                "{\"remark\":\"重复点击\"}", financeToken);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals("SUCCESS", parse(replay.body()).path("data").path("status").asText());
        assertEquals(2, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));
        assertEquals(2, TestCreditBillSettledHookRecorder.events().size());
        assertMoney("50.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ?",
                "prepay:in:REPAY_OVERPAY:" + repaymentId));
    }

    @Test
    void manualAllocationOrderAndInvalidPlanValidation() throws Exception {
        seedTwoBills();
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        long first = submitOffline(ownerToken, "80.00", "REQ-MAN-1");
        HttpResponse<String> approved = postJson("/api/v1/admin/credit/repayments/" + first + "/approve",
                "{\"allocations\":[{\"billId\":8102,\"amount\":\"20.00\"},{\"billId\":8101,\"amount\":\"60.00\"}]}",
                financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("SUCCESS", parse(approved.body()).path("data").path("status").asText());
        assertMoney("80.00", bd(parse(approved.body()).path("data").path("allocatedAmount").asText()));
        assertMoney("0.00", bd(parse(approved.body()).path("data").path("surplusAmount").asText()));
        assertEquals("PART_PAID", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8101",
                String.class));
        assertEquals("PART_PAID", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8102",
                String.class));
        assertMoney("20.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8102"));
        assertMoney("30.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8102"));
        assertMoney("60.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertMoney("40.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_bill_order WHERE is_paid_off = 1"));
        // PART_PAID 不触发钩子
        assertEquals(0, TestCreditBillSettledHookRecorder.events().size());
        assertMoney("-20.00", dec("SELECT change_amount FROM biz_credit_ledger WHERE idempotent_key = ?",
                "credit:repay:" + first + ":8102"));
        assertMoney("-60.00", dec("SELECT change_amount FROM biz_credit_ledger WHERE idempotent_key = ?",
                "credit:repay:" + first + ":8101"));
        assertMoney("70.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("930.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));

        long second = submitOffline(ownerToken, "10.00", "REQ-MAN-2");
        HttpResponse<String> badBill = postJson("/api/v1/admin/credit/repayments/" + second + "/approve",
                "{\"allocations\":[{\"billId\":999999,\"amount\":\"10.00\"}]}", financeToken);
        assertEquals(422, badBill.statusCode(), badBill.body());
        assertEquals("CREDIT_422_001", parse(badBill.body()).path("code").asText());

        HttpResponse<String> exceeds = postJson("/api/v1/admin/credit/repayments/" + second + "/approve",
                "{\"allocations\":[{\"billId\":8101,\"amount\":\"45.00\"}]}", financeToken);
        assertEquals(409, exceeds.statusCode(), exceeds.body());
        assertEquals("CREDIT_409_005", parse(exceeds.body()).path("code").asText());

        HttpResponse<String> planTooLarge = postJson("/api/v1/admin/credit/repayments/" + second + "/approve",
                "{\"allocations\":[{\"billId\":8101,\"amount\":\"5.00\"},{\"billId\":8102,\"amount\":\"6.00\"}]}",
                financeToken);
        assertEquals(422, planTooLarge.statusCode(), planTooLarge.body());
        assertEquals("CREDIT_422_001", parse(planTooLarge.body()).path("code").asText());

        HttpResponse<String> nonPositive = postJson("/api/v1/admin/credit/repayments/" + second + "/approve",
                "{\"allocations\":[{\"billId\":8101,\"amount\":\"0.00\"}]}", financeToken);
        assertEquals(422, nonPositive.statusCode(), nonPositive.body());
        assertEquals("CREDIT_422_001", parse(nonPositive.body()).path("code").asText());

        // 合法指定计划结清账单 8101 → SETTLED + 钩子仅该账单
        HttpResponse<String> finish = postJson("/api/v1/admin/credit/repayments/" + second + "/approve",
                "{\"allocations\":[{\"billId\":8101,\"amount\":\"10.00\"}]}", financeToken);
        assertEquals(200, finish.statusCode(), finish.body());
        assertEquals("PART_PAID", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8101",
                String.class));
        assertEquals("PART_PAID", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8102",
                String.class));
        assertMoney("30.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8101"));
        // 账单 8101 仍有 40 - 10 = 30 未还 → 仍 PART_PAID，无钩子
        assertEquals(0, TestCreditBillSettledHookRecorder.events().size());

        long third = submitOffline(ownerToken, "30.00", "REQ-MAN-3");
        HttpResponse<String> settleA = postJson("/api/v1/admin/credit/repayments/" + third + "/approve",
                "{\"allocations\":[{\"billId\":8101,\"amount\":\"30.00\"}]}", financeToken);
        assertEquals(200, settleA.statusCode(), settleA.body());
        assertEquals("SETTLED", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8101",
                String.class));
        assertEquals("PART_PAID", jdbcTemplate.queryForObject("SELECT status FROM biz_credit_bill WHERE id = 8102",
                String.class));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 71011"));
        assertEquals(0, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 71012"));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertEquals(8101L, TestCreditBillSettledHookRecorder.events().get(0).billId());
        assertTrue(TestCreditBillSettledHookRecorder.events().get(0).orderIds().contains(71011L));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertMoney("30.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8102"));
        assertMoney("30.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("970.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
    }

    @Test
    void concurrentDuplicateApprovalAllocatesExactlyOnce() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "1000.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8101L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(91001L, 8101L, 71011L, STORE, "100.00");
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        long repaymentId = submitOffline(ownerToken, "100.00", "REQ-CONC-1");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/approve",
                            "{}", financeToken);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                assertEquals(200, resp.statusCode(), resp.body());
                assertEquals("SUCCESS", parse(resp.body()).path("data").path("status").asText());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8101"));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("1000.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE store_id = ?", STORE));
        assertMoney("0.00", dec("SELECT surplus_amount FROM biz_credit_repayment WHERE id = ?", repaymentId));
    }

    @Test
    void offlineRejectRequiresReasonIsIdempotentAndBlocksApprove() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        long repaymentId = submitOffline(ownerToken, "100.00", "REQ-REJ-1");

        HttpResponse<String> blank = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/reject",
                "{\"reason\":\"   \"}", financeToken);
        assertEquals(400, blank.statusCode(), blank.body());
        assertEquals("COMMON_400_001", parse(blank.body()).path("code").asText());

        HttpResponse<String> rejected = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/reject",
                "{\"reason\":\"回单不清晰\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        JsonNode data = parse(rejected.body()).path("data");
        assertEquals("FAILED", data.path("status").asText());
        assertEquals("回单不清晰", data.path("rejectReason").asText());
        assertEquals(FINANCE_USER, data.path("verifyBy").asLong());
        assertTrue(!data.path("verifyTime").isNull());

        HttpResponse<String> rejectAgain = postJson("/api/v1/admin/credit/repayments/" + repaymentId + "/reject",
                "{\"reason\":\"重复驳回\"}", financeToken);
        assertEquals(200, rejectAgain.statusCode(), rejectAgain.body());
        assertEquals("FAILED", parse(rejectAgain.body()).path("data").path("status").asText());

        HttpResponse<String> approveRejected = postJson(
                "/api/v1/admin/credit/repayments/" + repaymentId + "/approve", "{}", financeToken);
        assertEquals(409, approveRejected.statusCode(), approveRejected.body());
        assertEquals("CREDIT_409_004", parse(approveRejected.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger"));
        assertMoney("100.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));

        // 同 requestNo 命中幂等返回原单（FAILED）；新 requestNo 创建新 PENDING 单
        HttpResponse<String> sameNo = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"100.00\",\"requestNo\":\"REQ-REJ-1\",\"receiptUrls\":[\"https://example.com/a.jpg\"]}",
                ownerToken);
        assertEquals(200, sameNo.statusCode(), sameNo.body());
        assertEquals(repaymentId, parse(sameNo.body()).path("data").path("id").asLong());
        assertEquals("FAILED", parse(sameNo.body()).path("data").path("status").asText());
        long newId = submitOffline(ownerToken, "100.00", "REQ-REJ-2");
        assertNotEquals(repaymentId, newId);
    }

    @Test
    void storeOwnerStaffAuthAndCrossStoreIdorProtection() throws Exception {
        seedCreditBase();
        createUser(9683, "13900009683", "门店店员", null);
        createMember(STORE * 10 + 2, STORE, 9683, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        createUser(OTHER_OWNER, OTHER_OWNER_PHONE, "他店老板", null);
        createOwnedStore(OTHER_STORE, OTHER_OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedCreditAccount(ACCOUNT_ID, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8101L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        String ownerToken = loginAndGetToken("13900009681");
        String staffToken = loginAndGetToken("13900009683");
        String otherOwnerToken = loginAndGetToken(OTHER_OWNER_PHONE);
        String warehouseToken = loginAndGetToken("13900009680");
        long repaymentId = submitOffline(ownerToken, "100.00", "REQ-IDOR-1");

        // STAFF 访问仅 OWNER 可用接口 → 403 AUTH_403_002
        HttpResponse<String> staffBills = get("/api/v1/store/credit/bills", staffToken);
        assertEquals(403, staffBills.statusCode(), staffBills.body());
        assertEquals("AUTH_403_002", parse(staffBills.body()).path("code").asText());
        HttpResponse<String> staffPay = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"10.00\",\"requestNo\":\"STAFF-1\",\"receiptUrls\":[\"https://example.com/a.jpg\"]}",
                staffToken);
        assertEquals(403, staffPay.statusCode(), staffPay.body());

        // 门店 A（9301）正常访问自己账单/还款
        assertEquals(200, get("/api/v1/store/credit/bills", ownerToken).statusCode());
        assertEquals(200, get("/api/v1/store/credit/bills/8101", ownerToken).statusCode());
        assertEquals(200, get("/api/v1/store/credit/repayments/" + repaymentId, ownerToken).statusCode());

        // 门店 B 越权访问门店 A 的账单/还款 → 403 AUTH_403_001（IDOR）
        HttpResponse<String> otherBill = get("/api/v1/store/credit/bills/8101", otherOwnerToken);
        assertEquals(403, otherBill.statusCode(), otherBill.body());
        assertEquals("AUTH_403_001", parse(otherBill.body()).path("code").asText());
        HttpResponse<String> otherRepayment = get("/api/v1/store/credit/repayments/" + repaymentId, otherOwnerToken);
        assertEquals(403, otherRepayment.statusCode(), otherRepayment.body());
        assertEquals("AUTH_403_001", parse(otherRepayment.body()).path("code").asText());
        // 门店 B 未开授信账户，发起还款 → 404 CREDIT_404_001（且不会串店）
        HttpResponse<String> otherSubmit = postJson("/api/v1/store/credit/repayments/offline",
                "{\"amount\":\"10.00\",\"requestNo\":\"OTHER-1\",\"receiptUrls\":[\"https://example.com/a.jpg\"]}",
                otherOwnerToken);
        assertEquals(404, otherSubmit.statusCode(), otherSubmit.body());
        assertEquals("CREDIT_404_001", parse(otherSubmit.body()).path("code").asText());

        // 非 FINANCE 角色（WAREHOUSE）与门店 OWNER 访问后台核销接口 → 403 AUTH_403_001
        HttpResponse<String> warehouseApprove = postJson(
                "/api/v1/admin/credit/repayments/" + repaymentId + "/approve", "{}", warehouseToken);
        assertEquals(403, warehouseApprove.statusCode(), warehouseApprove.body());
        assertEquals("AUTH_403_001", parse(warehouseApprove.body()).path("code").asText());
        HttpResponse<String> ownerApprove = postJson(
                "/api/v1/admin/credit/repayments/" + repaymentId + "/approve", "{}", ownerToken);
        assertEquals(403, ownerApprove.statusCode(), ownerApprove.body());
        assertEquals("AUTH_403_001", parse(ownerApprove.body()).path("code").asText());
    }
}
