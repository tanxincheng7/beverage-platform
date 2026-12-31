package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.credit.facade.CreditFacade;
import com.beverage.platform.credit.facade.PrepayDepositCommand;
import com.beverage.platform.credit.facade.ReturnOffsetCommand;
import com.beverage.platform.credit.facade.ReturnOffsetResult;
import com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder;

/**
 * 验收场景 6：赊销退货冲抵原账单欠款（防负欠款、已结清/超出部分转预存款、幂等、结清钩子）与
 * CreditFacade.depositToPrepay 幂等入账。
 */
class CreditReturnOffsetIntegrationTest extends CreditIntegrationTestSupport {

    private static final long ACCOUNT_ID = 9007;

    @Autowired
    private CreditFacade creditFacade;

    @Test
    void returnOffsetsOutstandingThenTransfersExcessToPrepayAndIsIdempotent() {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "300.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8401L, ACCOUNT_ID, STORE, "2026-12", LocalDate.of(2027, 1, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(94001L, 8401L, 74001L, STORE, "100.00");

        ReturnOffsetResult first = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(501L, 74001L, STORE, bd("30.00"), OWNER, "部分退货"));
        assertEquals(8401L, first.billId());
        assertMoney("30.00", first.offsetAmount());
        assertMoney("0.00", first.prepayAmount());
        assertMoney("70.00", first.billUnpaidAfter());
        assertMoney("70.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("230.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("70.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8401"));
        assertEquals("WAIT_REPAYMENT", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8401", String.class));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE idempotent_key = 'credit:return:501' "
                + "AND biz_type = 'CREDIT_RETURN_OFFSET' AND change_amount = -30.00 AND order_id = 74001"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_prepay_ledger"));

        // 同退货单重复调用幂等：不重复冲抵/不重复转预存
        ReturnOffsetResult replay = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(501L, 74001L, STORE, bd("30.00"), OWNER, "部分退货"));
        assertMoney("30.00", replay.offsetAmount());
        assertMoney("0.00", replay.prepayAmount());
        assertMoney("70.00", replay.billUnpaidAfter());
        assertMoney("70.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE idempotent_key = 'credit:return:501'"));

        // 第二次退货 80：订单剩余可冲抵本金 100-30=70；账单未还 70 → 冲抵 70 结清，剩余 10 转预存
        ReturnOffsetResult second = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(502L, 74001L, STORE, bd("80.00"), OWNER, "二次退货"));
        assertMoney("70.00", second.offsetAmount());
        assertMoney("10.00", second.prepayAmount());
        assertMoney("0.00", second.billUnpaidAfter());
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8401", String.class));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8401"));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 74001"));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("300.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("10.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'RECHARGE' AND change_amount = 10.00", "prepay:in:CREDIT_RETURN_OVERPAY:502"));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertTrue(TestCreditBillSettledHookRecorder.events().get(0).orderIds().contains(74001L));

        // 已结清后退货：全额转预存，不出现负欠款
        ReturnOffsetResult third = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(503L, 74001L, STORE, bd("20.00"), OWNER, "结清后退货"));
        assertMoney("0.00", third.offsetAmount());
        assertMoney("20.00", third.prepayAmount());
        assertMoney("0.00", third.billUnpaidAfter());
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8401", String.class));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("300.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("30.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ?",
                "prepay:in:CREDIT_RETURN_OVERPAY:503"));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
    }

    @Test
    void partialPaidBillReturnCapsAtUnpaidAndTransfersExcessToPrepay() {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "300.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8402L, ACCOUNT_ID, STORE, "2026-12", LocalDate.of(2027, 1, 15),
                "100.00", "40.00", "60.00", "PART_PAID");
        seedBillOrder(94002L, 8402L, 74002L, STORE, "100.00");

        ReturnOffsetResult result = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(601L, 74002L, STORE, bd("80.00"), OWNER, "部分已还后退货"));
        assertMoney("60.00", result.offsetAmount());
        assertMoney("20.00", result.prepayAmount());
        assertMoney("0.00", result.billUnpaidAfter());
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8402", String.class));
        assertMoney("40.00", dec("SELECT total_amount FROM biz_credit_bill WHERE id = 8402"));
        assertMoney("40.00", dec("SELECT paid_amount FROM biz_credit_bill WHERE id = 8402"));
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8402"));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 74002"));
        assertMoney("40.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("260.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("20.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
    }

    @Test
    void depositToPrepayIsIdempotentAndAudited() {
        seedCreditBase();
        PrepayDepositCommand command = new PrepayDepositCommand(STORE, bd("25.00"), PrepayLedgerBizType.RECHARGE,
                700L, "DEP-700", OWNER, "门店预存充值", "prepay:in:RECHARGE:700");
        var snapshot = creditFacade.depositToPrepay(command);
        assertMoney("25.00", snapshot.balance());
        assertMoney("25.00", snapshot.totalIn());
        assertMoney("0.00", snapshot.totalOut());
        var replay = creditFacade.depositToPrepay(command);
        assertMoney("25.00", replay.balance());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = 'prepay:in:RECHARGE:700' "
                + "AND biz_type = 'RECHARGE' AND change_amount = 25.00 AND balance_after = 25.00"));
        assertMoney("25.00", creditFacade.getPrepayAccount(STORE).balance());
        assertEquals(1, creditFacade.listPrepayLedgers(STORE).size());

        // 无账单关联订单退货：全额转预存，不产生负欠款
        ReturnOffsetResult noBill = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(701L, 79999L, STORE, bd("15.00"), OWNER, "无账单订单退货"));
        assertMoney("0.00", noBill.offsetAmount());
        assertMoney("15.00", noBill.prepayAmount());
        assertMoney("40.00", creditFacade.getPrepayAccount(STORE).balance());
        assertEquals(2, creditFacade.listPrepayLedgers(STORE).size());

        // 有账单关联但门店无授信账户：无欠款可冲抵，降级全额转预存并返回 offset=0
        seedBillOrder(94099L, 8499L, 74099L, STORE, "10.00");
        ReturnOffsetResult noAccount = creditFacade.offsetReturnAgainstOrderBill(
                new ReturnOffsetCommand(702L, 74099L, STORE, bd("5.00"), OWNER, "账户缺失退货"));
        assertMoney("0.00", noAccount.offsetAmount());
        assertMoney("5.00", noAccount.prepayAmount());
        assertMoney("45.00", creditFacade.getPrepayAccount(STORE).balance());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE idempotent_key = 'credit:return:702'"));
    }
}
