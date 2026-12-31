package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderReturnCompletedEvent;
import com.beverage.platform.dist.service.CommissionClawbackService;
import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;

/**
 * 验收场景 5：售后退货双策略佣金追回——
 * PROPORTIONAL 累计差分 HALF_UP 精确；FULL_ORDER 任意部分退货扣剩余全额；
 * 未解锁部分扣回保留 EARN 仅写负数 REVERSAL，解锁仅按剩余净额入账；
 * AVAILABLE 锁回 LOCKED_CLAWBACK；已打款 WITHDRAWN 状态不改，插负数 REVERSAL 且账户变负，后续新佣金解锁自动抵扣。
 */
class DistClawbackIntegrationTest extends DistIntegrationTestSupport {

    @Autowired
    private CommissionClawbackService clawbackService;

    @Autowired
    private PlatformMaintenanceScheduler scheduler;

    private void seedCompletedReturn(long returnId, long orderId, String goodsRefund) {
        jdbcTemplate.update("""
                INSERT INTO biz_return_order
                    (id, return_no, order_id, store_id, user_id, return_type, status, goods_refund_amount,
                     actual_refund_amount)
                VALUES (?, ?, ?, ?, ?, 'RETURN_GOODS', 'COMPLETED', ?, ?)
                """, returnId, "RT" + returnId, orderId, STORE, OWNER, bd(goodsRefund), bd(goodsRefund));
    }

    private OrderReturnCompletedEvent returnEvent(long orderId, long returnId, String returnMain, String orderMain,
                                                  boolean full) {
        return new OrderReturnCompletedEvent(orderId, returnId, bd(returnMain), bd(orderMain), full,
                LocalDateTime.now());
    }

    private void callReturn(long returnId, long orderId, String returnMain, String orderMain, boolean full) {
        seedCompletedReturn(returnId, orderId, returnMain);
        clawbackService.onReturnCompleted(returnEvent(orderId, returnId, returnMain, orderMain, full));
    }

    private String earnStatus(long ledgerId) {
        return jdbcTemplate.queryForObject("SELECT status FROM biz_dist_commission_ledger WHERE id = ?",
                String.class, ledgerId);
    }

    private String reversalsOf(long orderId) {
        return jdbcTemplate.queryForList("""
                SELECT CONCAT(commission_amount, ':', status, ':', return_id)
                  FROM biz_dist_commission_ledger
                 WHERE order_id = ? AND entry_type = 'REVERSAL'
                 ORDER BY id ASC
                """, String.class, orderId).toString();
    }

    @Test
    void proportionalCumulativeDifferenceRoundsHalfUpAndKeepsEarnUntilFullyClawed() {
        seedCreditBase();
        seedOrderRow(73202L, "ORD-73202", STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                "30.00", "0.00", "30.00", "30.00", LocalDateTime.now().plusDays(5));
        seedEarnLedger(86002L, 9122L, 73202L, "10.00", "WAIT_AFTER_SALE", "PROPORTIONAL");

        // 10 * 10/30 = 3.3333 → 3.33；EARN 保持 WAIT_AFTER_SALE
        callReturn(75003L, 73202L, "10.00", "30.00", false);
        assertEquals("WAIT_AFTER_SALE", earnStatus(86002L));
        assertMoney("3.33", dec("SELECT SUM(-commission_amount) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND entry_type = 'REVERSAL'"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"));

        // 累计 20/30：10 * 20/30 = 6.6667 → 6.67；本次差分 6.67 - 3.33 = 3.34
        callReturn(75004L, 73202L, "10.00", "30.00", false);
        assertEquals("WAIT_AFTER_SALE", earnStatus(86002L));
        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND entry_type = 'REVERSAL'"));
        assertMoney("3.34", dec("SELECT -commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND return_id = 75004"));
        assertMoney("6.67", dec("SELECT SUM(-commission_amount) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND entry_type = 'REVERSAL'"));

        // 累计 30/30 全额：本次差分 10.00 - 6.67 = 3.33；EARN 置 INVALID；累计冲销精确等于 10.00
        callReturn(75005L, 73202L, "10.00", "30.00", true);
        assertEquals("INVALID", earnStatus(86002L));
        assertMoney("3.33", dec("SELECT -commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND return_id = 75005"));
        assertMoney("10.00", dec("SELECT SUM(-commission_amount) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86002 AND entry_type = 'REVERSAL'"));
        assertMoney("10.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger WHERE id = 86002"),
                "部分扣回绝不改写原 EARN 金额");
    }

    @Test
    void fullOrderPolicyClawsRemainingOnAnyPartialReturnAndReplayIsIdempotent() {
        seedCreditBase();
        seedOrderRow(73205L, "ORD-73205", STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                "100.00", "0.00", "100.00", "100.00", LocalDateTime.now().plusDays(5));
        seedEarnLedger(86005L, 9122L, 73205L, "100.00", "WAIT_AFTER_SALE", "FULL_ORDER");

        OrderReturnCompletedEvent event = returnEvent(73205L, 75006L, "20.00", "100.00", false);
        seedCompletedReturn(75006L, 73205L, "20.00");
        clawbackService.onReturnCompleted(event);
        assertEquals("INVALID", earnStatus(86005L), "FULL_ORDER 任意部分退货即扣剩余全额并终结 EARN");
        assertMoney("-100.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86005 AND entry_type = 'REVERSAL'"));
        assertMoney("100.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger WHERE id = 86005"));

        // 同 returnId 重放幂等：不新增 REVERSAL
        clawbackService.onReturnCompleted(event);
        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86005 AND entry_type = 'REVERSAL'"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"));
    }

    @Test
    void partialReturnBeforeUnlockOnlyCreditsRemainingNetAndAvailableClawsBackToZero() {
        seedCreditBase();
        seedOrderRow(73206L, "ORD-73206", STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                "100.00", "0.00", "100.00", "100.00", LocalDateTime.now().minusDays(1));
        seedEarnLedger(86006L, 9122L, 73206L, "100.00", "WAIT_AFTER_SALE", "PROPORTIONAL");

        callReturn(75007L, 73206L, "20.00", "100.00", false);
        assertEquals("WAIT_AFTER_SALE", earnStatus(86006L));
        assertMoney("-20.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86006 AND entry_type = 'REVERSAL'"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_commission_account WHERE user_id = 9122"),
                "未解锁不提前入账");

        // 售后期满 Job 解锁：仅剩余净额 80.00 入账
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("AVAILABLE", earnStatus(86006L));
        assertMoney("80.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));

        // 后续退货累计 100/100：差分 80.00；AVAILABLE → LOCKED_CLAWBACK；账户扣回至 0
        callReturn(75008L, 73206L, "80.00", "100.00", false);
        assertEquals("LOCKED_CLAWBACK", earnStatus(86006L));
        assertMoney("-80.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86006 AND return_id = 75008 AND entry_type = 'REVERSAL'"));
        assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
        assertMoney("100.00", dec("SELECT SUM(-commission_amount) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86006 AND entry_type = 'REVERSAL'"));
        assertTrue(reversalsOf(73206L).contains("-20.00:REVERSAL:75007"));
        assertTrue(reversalsOf(73206L).contains("-80.00:REVERSAL:75008"));

        // 重放旧退货事件不重复扣回
        clawbackService.onReturnCompleted(returnEvent(73206L, 75008L, "80.00", "100.00", false));
        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86006 AND entry_type = 'REVERSAL'"));
        assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
    }

    @Test
    void withdrawnEarnKeepsStatusOnPartialReturnAndNegativeBalanceOffsetsNextUnlock() throws Exception {
        seedCreditBase();
        createUser(9122L, "13900009122", "推广员", null, "PROMOTER");
        String promoterToken = loginAndGetToken("13900009122");
        String financeToken = financeToken();

        // 已解锁 100 → 提现并财务打款 → EARN=WITHDRAWN
        seedOrderRow(73203L, "ORD-73203", STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                "100.00", "0.00", "100.00", "100.00", LocalDateTime.now().minusDays(1));
        seedEarnLedger(86003L, 9122L, 73203L, "100.00", "WAIT_AFTER_SALE", "PROPORTIONAL");
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("AVAILABLE", earnStatus(86003L));
        assertMoney("100.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));

        HttpResponse<String> submit = submitWithdraw(promoterToken, "WD-CLAWBACK-1", "100.00");
        assertEquals(200, submit.statusCode(), submit.body());
        long withdrawId = parse(submit.body()).path("data").path("id").asLong();
        HttpResponse<String> paid = postJson("/api/v1/admin/dist/withdraws/" + withdrawId + "/pay",
                "{\"receiptUrl\":\"https://example.com/pay.jpg\",\"payoutVoucherNo\":\"V20261231001\"}",
                financeToken);
        assertEquals(200, paid.statusCode(), paid.body());
        assertEquals("PAID", parse(paid.body()).path("data").path("status").asText());
        assertEquals("WITHDRAWN", earnStatus(86003L));
        assertMoney("0.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));
        assertMoney("100.00", dec("SELECT total_withdrawn FROM biz_commission_account WHERE user_id = 9122"));

        // 打款后部分退货 20：EARN 保持 WITHDRAWN，插负数 REVERSAL -20，账户 available 变负 -20
        callReturn(75009L, 73203L, "20.00", "100.00", false);
        assertEquals("WITHDRAWN", earnStatus(86003L), "已打款 EARN 严禁改状态");
        assertMoney("-20.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE related_ledger_id = 86003 AND return_id = 75009 AND entry_type = 'REVERSAL'"));
        assertMoney("100.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger WHERE id = 86003"));
        assertMoney("-20.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"));

        // 个人账户接口展示负数欠款提示
        HttpResponse<String> accountResp = get("/api/v1/dist/me/commission-account", promoterToken);
        assertEquals(200, accountResp.statusCode(), accountResp.body());
        var accountData = parse(accountResp.body()).path("data");
        assertTrue(accountData.path("negativeBalance").asBoolean());
        assertMoney("-20.00", bd(accountData.path("availableBalance").asText()));
        assertNotNull(accountData.path("debtWarning").asText());
        assertTrue(!accountData.path("debtWarning").asText().isBlank());

        // 新订单佣金 100 解锁后自动抵扣欠款 20，账户净额 80
        seedOrderRow(73204L, "ORD-73204", STORE, OWNER, "SHIPPED", "CASH", "WECHAT_JSAPI",
                "1000.00", "0.00", "1000.00", "1000.00", LocalDateTime.now().minusDays(1));
        seedEarnLedger(86004L, 9122L, 73204L, "100.00", "WAIT_AFTER_SALE", "PROPORTIONAL");
        assertEquals(true, scheduler.runUnlockCommissions());
        assertEquals("AVAILABLE", earnStatus(86004L));
        assertMoney("80.00", dec("SELECT available_balance FROM biz_commission_account WHERE user_id = 9122"),
                "新解锁佣金须先抵扣历史负余额挂账");
        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_ledger "
                + "WHERE order_id = 73204 AND entry_type = 'EARN' AND commission_amount = 100.00"));
    }
}
