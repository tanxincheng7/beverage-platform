package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 5（线上还款）：门店 OWNER 发起 CREDIT_REPAY 支付（biz_type=CREDIT_REPAY，order_id=repaymentId）→
 * WireMock 微信真实协议回调（验签/AES-GCM 解密）→ CreditRepaymentSpi 同事务核销并写账本/结清钩子；
 * 重复回调幂等；溢缴款转预存款；非法渠道拒绝。
 */
class CreditOnlineRepaymentIntegrationTest extends CreditIntegrationTestSupport {

    private static final long ACCOUNT_ID = 9006;

    @Test
    void wechatOnlineRepaymentCallbackAllocatesAndIsIdempotent() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8301L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        seedBillOrder(93001L, 8301L, 73001L, STORE, "100.00");
        String ownerToken = loginAndGetToken("13900009681");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_prepay_repay_1");

        HttpResponse<String> created = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"100.00\",\"channel\":\"WECHAT_JSAPI\",\"requestNo\":\"ON-1\",\"openid\":\"o_test_openid\"}",
                ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long repaymentId = data.path("repaymentId").asLong();
        String repaymentNo = data.path("repaymentNo").asText();
        long paymentId = data.path("paymentId").asLong();
        String paymentNo = data.path("paymentNo").asText();
        assertEquals("PENDING", data.path("status").asText());
        assertEquals("wx_prepay_repay_1", data.path("prepayId").asText());
        assertEquals("WECHAT_JSAPI", data.path("channel").asText());
        assertTrue(data.path("payParams").isObject());

        assertEquals("CREDIT_REPAY", jdbcTemplate.queryForObject(
                "SELECT biz_type FROM biz_payment_record WHERE id = ?", String.class, paymentId));
        assertEquals(repaymentId, jdbcTemplate.queryForObject(
                "SELECT order_id FROM biz_payment_record WHERE id = ?", Long.class, paymentId));
        assertEquals(repaymentNo, jdbcTemplate.queryForObject(
                "SELECT order_no FROM biz_payment_record WHERE id = ?", String.class, paymentId));
        assertEquals("PAYING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_payment_record WHERE id = ?", String.class, paymentId));
        assertEquals(paymentId, jdbcTemplate.queryForObject(
                "SELECT payment_id FROM biz_credit_repayment WHERE id = ?", Long.class, repaymentId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_payment_record WHERE idempotent_key = ?",
                "pay:" + repaymentNo + ":WECHAT_JSAPI:1"));

        // 同 requestNo 重复发起：复用还款单/进行中支付单，不新建还款单
        HttpResponse<String> repeated = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"100.00\",\"channel\":\"WECHAT_JSAPI\",\"requestNo\":\"ON-1\",\"openid\":\"o_test_openid\"}",
                ownerToken);
        assertEquals(200, repeated.statusCode(), repeated.body());
        assertEquals(repaymentId, parse(repeated.body()).path("data").path("repaymentId").asLong());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_repayment WHERE request_no = 'ON-1'"));

        // 同 requestNo 不同金额 → 409 CREDIT_409_004（不泄露/不复用）
        HttpResponse<String> mismatched = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"50.00\",\"channel\":\"WECHAT_JSAPI\",\"requestNo\":\"ON-1\"}", ownerToken);
        assertEquals(409, mismatched.statusCode(), mismatched.body());
        assertEquals("CREDIT_409_004", parse(mismatched.body()).path("code").asText());

        // 微信支付结果回调（真实签名 + AES-256-GCM 加密）
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "TXN-REPAY-1", 10000L);
        assertEquals(200, ack.statusCode(), ack.body());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_payment_record WHERE id = ?", String.class, paymentId));
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertEquals("TXN-REPAY-1", jdbcTemplate.queryForObject(
                "SELECT transaction_id FROM biz_credit_repayment WHERE id = ?", String.class, repaymentId));
        assertMoney("100.00", dec("SELECT allocated_amount FROM biz_credit_repayment WHERE id = ?", repaymentId));
        assertMoney("0.00", dec("SELECT surplus_amount FROM biz_credit_repayment WHERE id = ?", repaymentId));
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8301", String.class));
        assertEquals(1, count("SELECT is_paid_off FROM biz_credit_bill_order WHERE order_id = 73001"));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("500.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'CREDIT_BILL_REPAY' AND change_amount = -100.00",
                "credit:repay:" + repaymentId + ":8301"));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertEquals(8301L, TestCreditBillSettledHookRecorder.events().get(0).billId());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_notify_log WHERE biz_type = 'PAYMENT' AND idempotent_key = ?",
                String.class, "pay:notify:WECHAT_JSAPI:TXN-REPAY-1"));

        // 重复回调：幂等忽略，不重复核销/不重复记账/不重复触发钩子
        HttpResponse<String> replay = deliverWechatPaidCallback(paymentNo, "TXN-REPAY-1", 10000L);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE repayment_id = ?", repaymentId));
        assertEquals(1, TestCreditBillSettledHookRecorder.events().size());
        assertMoney("0.00", dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8301"));
    }

    @Test
    void onlineOverpaymentCreditsPrepay() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8302L, ACCOUNT_ID, STORE, "2026-10", LocalDate.of(2026, 11, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        String ownerToken = loginAndGetToken("13900009681");
        stubWechatPayCreate("WECHAT_APP", "wx_prepay_repay_2");
        HttpResponse<String> created = postJson("/api/v1/store/credit/repayments/online",
                "{\"amount\":\"150.00\",\"channel\":\"WECHAT_APP\",\"requestNo\":\"ON-OVER-1\",\"openid\":\"o_test_openid\"}",
                ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long repaymentId = data.path("repaymentId").asLong();
        String paymentNo = data.path("paymentNo").asText();
        HttpResponse<String> ack = deliverWechatPaidCallback(paymentNo, "TXN-REPAY-2", 15000L);
        assertEquals(200, ack.statusCode(), ack.body());
        assertMoney("100.00", dec("SELECT allocated_amount FROM biz_credit_repayment WHERE id = ?", repaymentId));
        assertMoney("50.00", dec("SELECT surplus_amount FROM biz_credit_repayment WHERE id = ?", repaymentId));
        assertMoney("50.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertMoney("50.00", dec("SELECT total_in FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'RECHARGE' AND change_amount = 50.00", "prepay:in:REPAY_OVERPAY:" + repaymentId));
        assertEquals("SETTLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_bill WHERE id = 8302", String.class));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
    }

    @Test
    void invalidRepaymentChannelIsRejected() throws Exception {
        seedCreditBase();
        seedCreditAccount(ACCOUNT_ID, STORE, "500.00", "0.00", "0.00", "NORMAL", 0, 0);
        String ownerToken = loginAndGetToken("13900009681");
        for (String badChannel : new String[] {"OFFLINE_TRANSFER", "CREDIT", "UNKNOWN"}) {
            HttpResponse<String> resp = postJson("/api/v1/store/credit/repayments/online",
                    "{\"amount\":\"10.00\",\"channel\":\"" + badChannel + "\",\"requestNo\":\"BAD-" + badChannel + "\"}",
                    ownerToken);
            assertEquals(400, resp.statusCode(), resp.body());
            assertEquals("COMMON_400_001", parse(resp.body()).path("code").asText());
        }
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_repayment"));
    }
}
