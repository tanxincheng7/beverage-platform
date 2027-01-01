package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderReturnApprovedEvent;
import com.beverage.platform.dist.service.CommissionReturnLockService;

import tools.jackson.databind.JsonNode;

/**
 * Kimi 红队 MAJOR 回归：佣金退货锁回提前到审核通过（不等待线上退款完成），
 * 打款审批强校验在途退货与 LOCKED_CLAWBACK；驳回后无其他在途退货时恢复 AVAILABLE。
 */
class CommissionReturnLockIntegrationTest extends ReturnIntegrationTestSupport {

    private static final long PROMOTER_ID = 9688L;
    private static final String PROMOTER_PHONE = "13900009688";

    @Autowired
    private CommissionReturnLockService commissionReturnLockService;

    private void seedAvailableEarn(long ledgerId, long userId, long orderId, String amount) {
        jdbcTemplate.update("""
                INSERT INTO biz_dist_commission_ledger
                    (id, user_id, order_id, order_no, store_id, buyer_user_id, level, entry_type, rule_type,
                     base_amount, commission_amount, clawback_policy, status, after_sale_expire_at, remark,
                     idempotent_key)
                VALUES (?, ?, ?, ?, ?, ?, 1, 'EARN', 'FIXED_PER_ORDER', 1.00, ?, 'PROPORTIONAL', 'AVAILABLE',
                        NOW(), '测试可用佣金', ?)
                """, ledgerId, userId, orderId, "ORD-" + orderId, STORE, OWNER, bd(amount),
                "seed:earn:lock:" + ledgerId);
    }

    private void seedAccount(long userId, String available) {
        jdbcTemplate.update("""
                INSERT INTO biz_commission_account
                    (id, user_id, available_balance, frozen_withdraw_amount, total_withdrawn, version)
                VALUES (?, ?, ?, 0.00, 0.00, 0)
                """, userId + 100000L, userId, bd(available));
    }

    private HttpResponse<String> submitWithdraw(String token, String requestNo, String amount) throws Exception {
        return postJson("/api/v1/dist/me/withdraws",
                "{\"amount\":\"" + amount + "\",\"bankAccountName\":\"张三\",\"bankName\":\"工商银行\","
                        + "\"bankCardNo\":\"6222020202021234\",\"requestNo\":\"" + requestNo + "\"}", token);
    }

    @Test
    void returnApprovedLocksAvailableEarnEarlyAndBlocksWithdrawPayWith409() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);

        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        seedAvailableEarn(88101L, PROMOTER_ID, orderId, "1000.00");
        seedAccount(PROMOTER_ID, "1000.00");

        HttpResponse<String> withdrawResp = submitWithdraw(promoterToken, "LOCK-WD-1", "1000.00");
        assertEquals(200, withdrawResp.statusCode(), withdrawResp.body());
        long withdrawId = parse(withdrawResp.body()).path("data").path("id").asLong();
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
        assertEquals(0, bd("1000.00").compareTo(dec(
                "SELECT frozen_withdraw_amount FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));

        // 发起破损仅退款并审核通过：线上退款仅 PROCESSING 未完成，但 AVAILABLE 佣金必须已被原子锁回
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-lock.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        stubWechatRefundProcessing("RF-LOCK-001", 2000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88101", String.class));
        assertEquals("APPROVED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, returnId));

        // 财务打款被强校验拦截：409 DIST_409_005（在途退货 + LOCKED_CLAWBACK 双重命中）
        HttpResponse<String> blocked = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-LOCK-1\"}", financeToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("DIST_409_005", parse(blocked.body()).path("code").asText());
        assertEquals("PENDING_REVIEW", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_commission_withdraw WHERE id = ?", String.class, withdrawId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE entry_type = 'PAYOUT' "
                + "AND user_id = ?", PROMOTER_ID));
    }

    @Test
    void completedClawbackDoesNotBlockLaterCommissionPayout() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String financeToken = financeToken();
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);
        long order1 = 73300L;
        long order2 = 73301L;
        // 已完结的退货锁回：EARN 终态 LOCKED_CLAWBACK + 已完成退货单 + 对应负数 REVERSAL（允许为终态）
        seedAvailableEarn(88301L, PROMOTER_ID, order1, "100.00");
        jdbcTemplate.update("""
                INSERT INTO biz_return_order
                    (id, return_no, order_id, store_id, user_id, return_type, status, goods_refund_amount,
                     actual_refund_amount, deleted)
                VALUES (75100, 'RT75100', ?, ?, ?, 'RETURN_GOODS', 'COMPLETED', 100.00, 100.00, 0)
                """, order1, STORE, OWNER);
        jdbcTemplate.update("""
                INSERT INTO biz_dist_commission_ledger
                    (id, user_id, order_id, order_no, store_id, buyer_user_id, level, entry_type, rule_type,
                     base_amount, commission_amount, clawback_policy, status, after_sale_expire_at,
                     related_ledger_id, return_id, remark, idempotent_key)
                VALUES (88302, ?, ?, ?, ?, ?, 1, 'REVERSAL', 'FIXED_PER_ORDER', 100.00, -100.00, 'PROPORTIONAL',
                        'REVERSAL', NOW(), 88301, 75100, '完结冲销', 'seed:rev:88302')
                """, PROMOTER_ID, order1, "ORD-" + order1, STORE, OWNER);
        jdbcTemplate.update("UPDATE biz_dist_commission_ledger SET status = 'LOCKED_CLAWBACK' WHERE id = 88301");
        // 新订单佣金 100 解锁 AVAILABLE，应可正常提现打款（不被已完结历史 LOCKED_CLAWBACK 永久拦截）
        seedAvailableEarn(88303L, PROMOTER_ID, order2, "100.00");
        seedAccount(PROMOTER_ID, "100.00");

        HttpResponse<String> submit = submitWithdraw(promoterToken, "LOCK-WD-AFTER-1", "100.00");
        assertEquals(200, submit.statusCode(), submit.body());
        long withdrawId = parse(submit.body()).path("data").path("id").asLong();
        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-AFTER-1\"}", financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        assertEquals("PAID", parse(paid.body()).path("data").path("status").asText());
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
        assertEquals(0, bd("100.00").compareTo(dec(
                "SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
    }

    @Test
    void rejectedReturnRestoresLockedClawbackToAvailableWhenNoOtherInflightReturn() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        seedAvailableEarn(88201L, PROMOTER_ID, orderId, "500.00");
        seedAccount(PROMOTER_ID, "500.00");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-restore.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        // 模拟该申请已进入审核通过路径锁定佣金
        commissionReturnLockService.onReturnApproved(new OrderReturnApprovedEvent(orderId, returnId,
                "DAMAGE_REFUND", LocalDateTime.now()));
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88201", String.class));

        // 驳回（无其他在途退货、无冲销流水）→ 恢复 AVAILABLE
        HttpResponse<String> rejected = rejectReturn(adminToken, returnId, "误提交");
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertEquals("REJECTED", parse(rejected.body()).path("data").path("status").asText());
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88201", String.class));
        assertEquals(0, bd("500.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
        assertEquals(200, get("/api/v1/dist/me/commission-account", promoterToken).statusCode());
    }

    @Test
    void zeroClawbackOnCompletedReturnReleasesLockAndAllowsLaterPayout() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);
        // 订单 10 箱 * 10.00 = 100.00；佣金 0.01 按比例冲销 0.01 * 10.00 / 100.00 = 0.001 -> HALF_UP 0.00（claw == 0 不生成 REVERSAL）
        long orderId = createPaidOrderViaWechat(ownerToken, 10, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        seedAvailableEarn(88401L, PROMOTER_ID, orderId, "0.01");
        seedAccount(PROMOTER_ID, "0.01");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-zero-claw.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        stubWechatRefundSuccess("RF-ZERO-CLAW", 10000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());

        // 冲销舍入为 0.00：不产生 REVERSAL，EARN 必须从 LOCKED_CLAWBACK 收敛回 AVAILABLE，不永久冻结
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE entry_type = 'REVERSAL' "
                + "AND order_id = ?", orderId));
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88401", String.class));
        assertEquals(0, bd("0.01").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));

        // 后续提现打款不再被历史 LOCKED_CLAWBACK 永久拦截
        HttpResponse<String> submit = submitWithdraw(promoterToken, "LOCK-WD-ZERO-1", "0.01");
        assertEquals(200, submit.statusCode(), submit.body());
        long withdrawId = parse(submit.body()).path("data").path("id").asLong();
        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-ZERO-1\"}", financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        assertEquals("PAID", parse(paid.body()).path("data").path("status").asText());
        assertEquals(0, bd("0.01").compareTo(dec(
                "SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
    }

    @Test
    void partialClawbackOnCompletedReturnRestoresResidualAvailableAndPaysRemainder() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);
        // 订单 100.00；佣金 10.00 按比例冲销 10.00 * 10.00 / 100.00 = 1.00，剩余 9.00 应可继续提现
        long orderId = createPaidOrderViaWechat(ownerToken, 10, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        seedAvailableEarn(88501L, PROMOTER_ID, orderId, "10.00");
        seedAccount(PROMOTER_ID, "10.00");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-partial-claw.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        stubWechatRefundSuccess("RF-PART-CLAW", 10000, 1000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());

        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE entry_type = 'REVERSAL' "
                + "AND order_id = ? AND commission_amount = -1.00", orderId));
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88501", String.class));
        assertEquals(0, bd("9.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));

        HttpResponse<String> submit = submitWithdraw(promoterToken, "LOCK-WD-PART-1", "9.00");
        assertEquals(200, submit.statusCode(), submit.body());
        long withdrawId = parse(submit.body()).path("data").path("id").asLong();
        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-PART-1\"}", financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        assertEquals("PAID", parse(paid.body()).path("data").path("status").asText());
        assertEquals(0, bd("9.00").compareTo(dec(
                "SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
    }

    /**
     * 真实全链路（审批/完结/驳回/撤回/打款均走 HTTP 入口，不手工调用 Hook）：
     * R1 审核通过锁回 LOCKED_CLAWBACK → R1 收货退款完结时 R2/R3 仍在途保持锁回并产生比例冲销 →
     * 财务驳回 R2（R3 仍在途，保持锁回）→ 门店撤回 R3（无其他在途）→ EARN 收敛恢复 AVAILABLE 可正常提现打款。
     */
    @Test
    void realApproveCompleteRejectAndWithdrawChainConvergesLockedClawbackToAvailable() throws Exception {
        seedCreditBase();
        createUser(PROMOTER_ID, PROMOTER_PHONE, "推广员", null, "PROMOTER");
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String whToken = loginAndGetToken("13900009680");
        String promoterToken = loginAndGetToken(PROMOTER_PHONE);

        long orderId = createPaidOrderViaWechat(ownerToken, 5, "WECHAT_JSAPI"); // 5 箱 * 10.00 = 50.00
        shipOrder(orderId, whToken);
        long itemId = orderItemId(orderId, "NORMAL");
        seedAvailableEarn(88601L, PROMOTER_ID, orderId, "100.00");
        seedAccount(PROMOTER_ID, "100.00");

        long r1 = parse(submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]", returnItemsJson(itemId, 1))
                .body()).path("data").path("id").asLong();
        HttpResponse<String> r1Approved = approveReturn(adminToken, r1);
        assertEquals(200, r1Approved.statusCode(), r1Approved.body());
        // ① 审核通过事务内立即锁回
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88601", String.class));

        long r2 = parse(submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]", returnItemsJson(itemId, 1))
                .body()).path("data").path("id").asLong();
        long r3 = parse(submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]", returnItemsJson(itemId, 1))
                .body()).path("data").path("id").asLong();

        // ③-1 R1 收货并线上退款成功完结：R2/R3 仍在途，EARN 保持 LOCKED_CLAWBACK 且产生比例冲销 100*10/50=20
        long r1Item = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_return_item WHERE return_id = ? AND item_type = 'NORMAL' LIMIT 1",
                Long.class, r1);
        stubWechatRefundSuccess("RF-R2-LOCK-1", 5000, 1000);
        HttpResponse<String> r1Received = receiveReturn(whToken, r1, Map.of(r1Item, "GOOD_STOCK"));
        assertEquals(200, r1Received.statusCode(), r1Received.body());
        assertEquals("COMPLETED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, r1));
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88601", String.class));
        assertEquals(0, bd("-20.00").compareTo(dec(
                "SELECT commission_amount FROM biz_dist_commission_ledger WHERE order_id = ? AND entry_type = 'REVERSAL'",
                orderId)));
        assertEquals(0, bd("80.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));

        // ③-2 财务驳回 R2：R3 仍在途（PENDING），不得提前恢复
        HttpResponse<String> r2Rejected = rejectReturn(adminToken, r2, "误提交");
        assertEquals(200, r2Rejected.statusCode(), r2Rejected.body());
        assertEquals("REJECTED", parse(r2Rejected.body()).path("data").path("status").asText());
        assertEquals("LOCKED_CLAWBACK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88601", String.class));

        // ③-3 门店撤回 R3：无其他在途退货且净余额 80>0 → EARN 收敛恢复 AVAILABLE
        HttpResponse<String> r3Cancelled = postEmpty("/api/v1/store/returns/" + r3 + "/cancel", ownerToken);
        assertEquals(200, r3Cancelled.statusCode(), r3Cancelled.body());
        assertEquals("CANCELLED", parse(r3Cancelled.body()).path("data").path("status").asText());
        assertEquals("AVAILABLE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_commission_ledger WHERE id = 88601", String.class));
        assertEquals(0, bd("-20.00").compareTo(dec(
                "SELECT SUM(commission_amount) FROM biz_dist_commission_ledger WHERE order_id = ? AND entry_type = 'REVERSAL'",
                orderId)));

        // 收敛后可正常提现打款（不再被历史 LOCKED_CLAWBACK 永久拦截）
        HttpResponse<String> submit = submitWithdraw(promoterToken, "LOCK-WD-REAL-1", "80.00");
        assertEquals(200, submit.statusCode(), submit.body());
        long withdrawId = parse(submit.body()).path("data").path("id").asLong();
        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"payoutVoucherNo\":\"V-REAL-1\"}", financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        assertEquals("PAID", parse(paid.body()).path("data").path("status").asText());
        assertEquals(0, bd("80.00").compareTo(dec(
                "SELECT total_withdrawn FROM biz_commission_account WHERE user_id = ?", PROMOTER_ID)));
    }
}
