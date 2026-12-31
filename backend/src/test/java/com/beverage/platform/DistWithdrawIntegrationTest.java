package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderReturnCompletedEvent;
import com.beverage.platform.dist.service.CommissionClawbackService;
import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6/7：提现提交行锁并发（5 线程各提 600 / 余额 1000 恰 1 成功 4 笔 409 DIST_409_004）、
 * requestNo 幂等、待审期间退货致负余额打款拦截 409 DIST_409_005、财务驳回、打款成功 PAYOUT 负数+重复打款幂等、
 * 非财务 403、个人团队/流水/账户（负数欠款提示）/提现记录仅本人数据。
 */
class DistWithdrawIntegrationTest extends DistIntegrationTestSupport {

    private static final long PROMOTER_ID = 9122L;
    private static final String PROMOTER_PHONE = "13900009122";

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    @Autowired
    private CommissionClawbackService clawbackService;

    private void seedPromoter() {
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员甲", null, "PROMOTER");
    }

    private void seedExpiredEarn(long orderId, long ledgerId, long userId, String amount) {
        seedOrderRow(orderId, "ORD-" + orderId, STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                amount, "0.00", amount, amount, LocalDateTime.now().minusDays(1));
        seedEarnLedger(ledgerId, userId, orderId, amount, "WAIT_AFTER_SALE", "PROPORTIONAL");
    }

    @Test
    void fiveConcurrentWithdrawRequestsOnlyOneSucceeds() throws Exception {
        seedCreditBase();
        seedPromoter();
        seedCommissionAccount(PROMOTER_ID, "1000.00", "0.00", "0.00");
        String token = loginAndGetToken(PROMOTER_PHONE);

        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 5; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return submitWithdraw(token, "CONC-REQ-" + index, "600.00");
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int success = 0;
            int insufficient = 0;
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                if (resp.statusCode() == 200) {
                    success++;
                    assertEquals("PENDING_REVIEW", parse(resp.body()).path("data").path("status").asText());
                } else {
                    assertEquals(409, resp.statusCode(), resp.body());
                    assertEquals("DIST_409_004", parse(resp.body()).path("code").asText());
                    insufficient++;
                }
            }
            assertEquals(1, success, "5 线程并发各提 600，余额 1000 只能成功 1 笔");
            assertEquals(4, insufficient, "其余 4 笔必须 409 DIST_409_004");
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, count("SELECT COUNT(*) FROM biz_commission_withdraw WHERE user_id = ?", PROMOTER_ID));
        assertMoney("400.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID));
        assertMoney("600.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
    }

    @Test
    void concurrentSameRequestNoReturnsSingleWithdrawAndFreezesOnce() throws Exception {
        seedCreditBase();
        seedPromoter();
        seedCommissionAccount(PROMOTER_ID, "1000.00", "0.00", "0.00");
        String token = loginAndGetToken(PROMOTER_PHONE);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            // 首笔恰好占满全部可提现余额（amount=available=1000），并发同 requestNo 仍必须幂等返回同一申请
            Future<HttpResponse<String>> first = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return submitWithdraw(token, "SAME-CONC-REQ", "1000.00");
            });
            Future<HttpResponse<String>> second = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return submitWithdraw(token, "SAME-CONC-REQ", "1000.00");
            });
            start.countDown();
            HttpResponse<String> r1 = first.get(30, TimeUnit.SECONDS);
            HttpResponse<String> r2 = second.get(30, TimeUnit.SECONDS);
            assertEquals(200, r1.statusCode(), r1.body());
            assertEquals(200, r2.statusCode(), r2.body());
            assertEquals(parse(r1.body()).path("data").path("id").asLong(),
                    parse(r2.body()).path("data").path("id").asLong(), "并发同 requestNo 应幂等返回同一提现单");
            assertEquals(1, count("SELECT COUNT(*) FROM biz_commission_withdraw WHERE user_id = ?", PROMOTER_ID));
            assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                    PROMOTER_ID), "并发同 requestNo 只能冻结一次");
            assertMoney("1000.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                    PROMOTER_ID));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void submitIsIdempotentByRequestNoAndValidatesAmountAndBankFields() throws Exception {
        seedCreditBase();
        seedPromoter();
        seedCommissionAccount(PROMOTER_ID, "1000.00", "0.00", "0.00");
        String token = loginAndGetToken(PROMOTER_PHONE);

        HttpResponse<String> first = submitWithdraw(token, "IDEM-REQ-1", "100.00");
        assertEquals(200, first.statusCode(), first.body());
        long withdrawId = parse(first.body()).path("data").path("id").asLong();
        assertMoney("900.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("100.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        HttpResponse<String> replay = submitWithdraw(token, "IDEM-REQ-1", "100.00");
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(withdrawId, parse(replay.body()).path("data").path("id").asLong());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_commission_withdraw WHERE user_id = ?", PROMOTER_ID));
        assertMoney("900.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID), "重复 requestNo 不得二次冻结");
        assertMoney("100.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        HttpResponse<String> conflict = submitWithdraw(token, "IDEM-REQ-1", "200.00");
        assertEquals(409, conflict.statusCode(), conflict.body());
        assertEquals("DIST_409_003", parse(conflict.body()).path("code").asText());

        HttpResponse<String> zero = submitWithdraw(token, "BAD-AMOUNT", "0.00");
        assertEquals(400, zero.statusCode(), zero.body());
        HttpResponse<String> noBank = postJson("/api/v1/dist/me/withdraws",
                "{\"amount\":\"10.00\",\"requestNo\":\"NO-BANK\"}", token);
        assertEquals(400, noBank.statusCode(), noBank.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_commission_withdraw WHERE user_id = ?", PROMOTER_ID));
    }

    @Test
    void pendingWithdrawBlockedByNegativeBalanceAfterReturnThenFinanceCanReject() throws Exception {
        seedCreditBase();
        seedPromoter();
        String token = loginAndGetToken(PROMOTER_PHONE);
        String financeToken = financeToken();
        seedExpiredEarn(73301L, 87001L, PROMOTER_ID, "100.00");
        assertEquals(true, scheduler.runUnlockCommissions());
        assertMoney("100.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        HttpResponse<String> submitted = submitWithdraw(token, "NEG-REQ-1", "80.00");
        assertEquals(200, submitted.statusCode(), submitted.body());
        long withdrawId = parse(submitted.body()).path("data").path("id").asLong();
        assertMoney("20.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("80.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        // 待审期间整单退货：EARN AVAILABLE → LOCKED_CLAWBACK，账户扣回 100 → available 20 - 100 = -80
        jdbcTemplate.update("""
                INSERT INTO biz_return_order
                    (id, return_no, order_id, store_id, user_id, return_type, status, goods_refund_amount,
                     actual_refund_amount)
                VALUES (75101, 'RT75101', 73301, ?, ?, 'RETURN_GOODS', 'COMPLETED', 100.00, 100.00)
                """, STORE, OWNER);
        clawbackService.onReturnCompleted(new OrderReturnCompletedEvent(73301L, 75101L, bd("100.00"), bd("100.00"),
                true, LocalDateTime.now()));
        assertMoney("-80.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 87001", String.class));

        // 财务打款被负余额风控拦截：409 DIST_409_005，提现单保持 PENDING_REVIEW，不产生 PAYOUT
        HttpResponse<String> blocked = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-NEG-1\"}", financeToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("DIST_409_005", parse(blocked.body()).path("code").asText());
        assertEquals("PENDING_REVIEW", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_commission_withdraw WHERE id = ?", String.class, withdrawId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE entry_type = 'PAYOUT'"));
        assertMoney("80.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        // 驳回原因必填；合法驳回解冻回 available → 0
        HttpResponse<String> blankReason = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/reject",
                "{\"reason\":\"   \"}", financeToken);
        assertEquals(400, blankReason.statusCode(), blankReason.body());
        HttpResponse<String> rejected = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/reject",
                "{\"reason\":\"负余额待追偿，退回申请\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertEquals("REJECTED", parse(rejected.body()).path("data").path("status").asText());
        assertEquals(FINANCE_USER, parse(rejected.body()).path("data").path("reviewBy").asLong());
        assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("0.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        // 重复驳回幂等：不重复解冻
        HttpResponse<String> replay = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/reject",
                "{\"reason\":\"重复驳回\"}", financeToken);
        assertEquals(200, replay.statusCode(), replay.body());
        assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("0.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
    }

    @Test
    void financePayWritesNegativePayoutKeepsEarnAmountReplayIdempotentAndMasksBankCard() throws Exception {
        seedCreditBase();
        seedPromoter();
        String token = loginAndGetToken(PROMOTER_PHONE);
        String financeToken = financeToken();
        seedExpiredEarn(73302L, 87002L, PROMOTER_ID, "100.00");
        assertEquals(true, scheduler.runUnlockCommissions());

        HttpResponse<String> submitted = submitWithdraw(token, "PAY-REQ-1", "60.00");
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode submitData = parse(submitted.body()).path("data");
        long withdrawId = submitData.path("id").asLong();
        assertEquals("6222********1234", submitData.path("bankCardNoMask").asText());
        assertFalse(submitted.body().contains("6222020202021234"), "响应不得返回完整银行卡号");
        assertEquals("6222********1234", jdbcTemplate.queryForObject(
                "SELECT bank_card_no FROM biz_commission_withdraw WHERE id = ?", String.class, withdrawId));

        // 打款凭证与回单图均缺失 → 400
        HttpResponse<String> missingProof = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{}", financeToken);
        assertEquals(400, missingProof.statusCode(), missingProof.body());
        assertEquals("PENDING_REVIEW", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_commission_withdraw WHERE id = ?", String.class, withdrawId));

        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V20261231001\"}", financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        JsonNode paidData = parse(paid.body()).path("data");
        assertEquals("PAID", paidData.path("status").asText());
        assertEquals(FINANCE_USER, paidData.path("paidBy").asLong());
        assertEquals("V20261231001", paidData.path("payoutVoucherNo").asText());
        assertNotNull(paidData.path("paidTime").asText());
        assertEquals(1, paidData.path("ledgerIds").size());
        assertEquals(87002L, paidData.path("ledgerIds").get(0).asLong());

        assertMoney("40.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("0.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("60.00", dec("SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        Map<String, Object> payout = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE withdraw_id = ? AND entry_type = 'PAYOUT'", withdrawId);
        assertMoney("-60.00", (java.math.BigDecimal) payout.get("commission_amount"));
        assertEquals("PAID", payout.get("status"));
        assertEquals("commission:payout:" + withdrawId, payout.get("idempotent_key"));
        assertEquals(PROMOTER_ID, ((Number) payout.get("user_id")).longValue());

        // 原 EARN 行仅作 WITHDRAWN 兼容标记，金额与类型绝不被改写
        Map<String, Object> earn = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE id = 87002");
        assertEquals("EARN", earn.get("entry_type"));
        assertEquals("WITHDRAWN", earn.get("status"));
        assertMoney("100.00", (java.math.BigDecimal) earn.get("commission_amount"));

        // 重复打款幂等：不重复插 PAYOUT、不重复累计打款
        HttpResponse<String> replay = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"receiptUrl\":\"https://example.com/receipt.jpg\"}", financeToken);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals("PAID", parse(replay.body()).path("data").path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE withdraw_id = ? "
                + "AND entry_type = 'PAYOUT'", withdrawId));
        assertMoney("40.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("60.00", dec("SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        // 第二笔提现被驳回：available/frozen 精确回滚
        HttpResponse<String> second = submitWithdraw(token, "REJ-REQ-1", "20.00");
        assertEquals(200, second.statusCode(), second.body());
        long secondId = parse(second.body()).path("data").path("id").asLong();
        assertMoney("20.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("20.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        HttpResponse<String> rejected = postJson("/api/v1/admin/dist/withdraws/" + secondId + "/reject",
                "{\"reason\":\"资料不齐\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertEquals("REJECTED", parse(rejected.body()).path("data").path("status").asText());
        assertMoney("40.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));
        assertMoney("0.00", dec("SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?",
                PROMOTER_ID));

        // 个人提现记录与后台列表
        HttpResponse<String> mine = get("/api/v1/dist/me/withdraws", token);
        assertEquals(200, mine.statusCode(), mine.body());
        assertEquals(2, parse(mine.body()).path("data").size());
        HttpResponse<String> adminList = get("/api/v1/admin/dist/withdraws?status=PAID&userId=" + PROMOTER_ID,
                financeToken);
        assertEquals(200, adminList.statusCode(), adminList.body());
        assertEquals(1, parse(adminList.body()).path("data").size());
        assertEquals(withdrawId, parse(adminList.body()).path("data").get(0).path("id").asLong());
    }

    @Test
    void nonFinanceRolesForbiddenAndPersonalEndpointsOnlySeeOwnData() throws Exception {
        seedCreditBase();
        createAdminUser();
        seedPromoter();
        createUser(9123L, "13900009123", "推广员乙", null, "PROMOTER");
        createUser(9124L, "13900009124", "推广员丙", null, "PROMOTER");
        createUser(9125L, "13900009125", "无关推广员", null, "PROMOTER");
        seedRelation(7030L, PROMOTER_ID, null, "/", 0, "ACTIVE");
        seedRelation(7031L, 9123L, 7030L, "/7030/", 1, "ACTIVE");
        seedRelation(7032L, 9124L, 7031L, "/7030/7031/", 2, "ACTIVE");
        seedRelation(7033L, 9125L, null, "/", 0, "ACTIVE");
        seedEarnLedger(87009L, PROMOTER_ID, 73309L, "5.00", "WAIT_AFTER_SALE", "PROPORTIONAL");
        seedEarnLedger(87010L, 9123L, 73310L, "7.00", "WAIT_AFTER_SALE", "PROPORTIONAL");
        seedCommissionAccount(PROMOTER_ID, "-12.34", "0.00", "0.00");
        seedCommissionAccount(9123L, "7.00", "0.00", "0.00");
        seedCommissionAccount(9125L, "50.00", "0.00", "0.00");

        String promoterToken = loginAndGetToken(PROMOTER_PHONE);
        String promoter2Token = loginAndGetToken("13900009123");
        String adminToken = adminToken();
        String warehouseToken = loginAndGetToken("13900009680");

        // 个人团队：直接（1 级）与间推（2 级）
        HttpResponse<String> team = get("/api/v1/dist/me/team", promoterToken);
        assertEquals(200, team.statusCode(), team.body());
        JsonNode teamData = parse(team.body()).path("data");
        assertEquals(1, teamData.path("direct").size());
        assertEquals(9123L, teamData.path("direct").get(0).path("userId").asLong());
        assertEquals(1, teamData.path("indirect").size());
        assertEquals(9124L, teamData.path("indirect").get(0).path("userId").asLong());
        HttpResponse<String> team2 = get("/api/v1/dist/me/team", promoter2Token);
        assertEquals(1, parse(team2.body()).path("data").path("direct").size());
        assertEquals(0, parse(team2.body()).path("data").path("indirect").size());

        // 账户余额（负余额欠款提示）与流水仅本人
        HttpResponse<String> account = get("/api/v1/dist/me/commission-account", promoterToken);
        assertEquals(200, account.statusCode(), account.body());
        JsonNode accData = parse(account.body()).path("data");
        assertMoney("-12.34", bd(accData.path("availableBalance").asText()));
        assertTrue(accData.path("negativeBalance").asBoolean());
        assertFalse(accData.path("debtWarning").asText().isBlank());

        HttpResponse<String> ledger = get("/api/v1/dist/me/commission-ledger", promoterToken);
        assertEquals(200, ledger.statusCode(), ledger.body());
        JsonNode ledgerData = parse(ledger.body()).path("data");
        assertEquals(1, ledgerData.size());
        assertEquals(87009L, ledgerData.get(0).path("id").asLong());
        assertEquals(PROMOTER_ID, ledgerData.get(0).path("userId").asLong());

        HttpResponse<String> ledger2 = get("/api/v1/dist/me/commission-ledger", promoter2Token);
        assertEquals(1, parse(ledger2.body()).path("data").size());
        assertEquals(87010L, parse(ledger2.body()).path("data").get(0).path("id").asLong());

        // 非 FINANCE 角色（ADMIN / WAREHOUSE / PROMOTER）调用驳回/打款 → 403 AUTH_403_001
        for (String deniedToken : List.of(adminToken, warehouseToken, promoterToken)) {
            HttpResponse<String> payDenied = postJson("/api/v1/admin/dist/withdraws/1/pay",
                    "{\"payoutVoucherNo\":\"V-X\"}", deniedToken);
            assertEquals(403, payDenied.statusCode(), payDenied.body());
            assertEquals("AUTH_403_001", parse(payDenied.body()).path("code").asText());
            HttpResponse<String> rejectDenied = postJson("/api/v1/admin/dist/withdraws/1/reject",
                    "{\"reason\":\"无权\"}", deniedToken);
            assertEquals(403, rejectDenied.statusCode(), rejectDenied.body());
            assertEquals("AUTH_403_001", parse(rejectDenied.body()).path("code").asText());
            HttpResponse<String> listDenied = get("/api/v1/admin/dist/withdraws", deniedToken);
            assertEquals(403, listDenied.statusCode(), listDenied.body());
        }
        // 非 PROMOTER/SALESMAN（门店 OWNER）访问个人佣金接口 → 403
        String ownerToken = loginAndGetToken("13900009681");
        HttpResponse<String> ownerDenied = get("/api/v1/dist/me/commission-account", ownerToken);
        assertEquals(403, ownerDenied.statusCode(), ownerDenied.body());
        assertEquals("AUTH_403_001", parse(ownerDenied.body()).path("code").asText());
        HttpResponse<String> ownerWithdrawDenied = get("/api/v1/dist/me/withdraws", ownerToken);
        assertEquals(403, ownerWithdrawDenied.statusCode(), ownerWithdrawDenied.body());
    }
}
