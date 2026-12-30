package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.beverage.platform.payment.service.PaymentCompensationService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

/**
 * M4 红队 MAJOR：REFUNDING 无退款单悬挂修复（条件 c）——
 * 仅整单取消秒退 SELF_INSTANT_REFUND + 超 2 分钟缓冲 + 单笔成功支付单才自动补退；
 * AFTER_SALE_REFUND 绝不误退；缓冲期内不抢跑；多成功支付单歧义单只 ERROR 告警不盲退。
 */
@ExtendWith(OutputCaptureExtension.class)
class PaymentRefundingCompensationIntegrationTest extends PaymentIntegrationTestSupport {

    @Autowired
    private PaymentCompensationService compensationService;

    private void insertSuccessPayment(long paymentId, String paymentNo, String channel, long orderId,
                                      String orderNo, BigDecimal amount, String txn) {
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (?, ?, ?, ?, 9301, 'ORDER', ?, ?, 'SUCCESS', ?, ?, 'NOT_REQUIRED', 0.00, ?)
                """, paymentId, paymentNo, orderId, orderNo, channel, amount, txn, paymentNo,
                "pay:" + orderNo + ":" + channel + ":" + paymentId);
    }

    @Test
    void refundingSelfInstantRefundSinglePaymentBeyondBufferIsCompletedByCompensation() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertSuccessPayment(990701L, "PAY-REFUNDING-1", "WECHAT_JSAPI", orderId, orderNo, bd("20.00"), "TX-REFUNDING-1");
        jdbcTemplate.update("""
                UPDATE biz_order SET paid_amount = 20.00, status = 'REFUNDING', cancel_type = 'SELF_INSTANT_REFUND',
                       update_time = DATE_SUB(NOW(), INTERVAL 3 MINUTE)
                 WHERE id = ?
                """, orderId);
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-REFUNDING-1\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T21:10:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");

        assertEquals(1, compensationService.compensateLatePaidPaymentsWithoutRefund());
        Map<String, Object> refund = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE payment_id = 990701");
        assertEquals("SUCCESS", refund.get("status"));
        assertEquals("refund:late-pay:990701", refund.get("idempotent_key"));
        assertEquals("PAY-REFUNDING-1:late", refund.get("out_refund_no"));
        assertEquals("RF-REFUNDING-1", refund.get("third_refund_id"));
        Map<String, Object> pay = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_payment_record WHERE id = 990701");
        assertEquals("REFUNDED", pay.get("status"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) pay.get("refunded_amount")));
        Map<String, Object> order = jdbcTemplate.queryForMap(
                "SELECT status, refunded_amount FROM biz_order WHERE id = ?", orderId);
        assertEquals("REFUNDED", order.get("status"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) order.get("refunded_amount")));
    }

    @Test
    void refundingAfterSaleRefundWithoutRefundRecordIsNeverAutoRefunded() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertSuccessPayment(990702L, "PAY-AFTERSALE-1", "WECHAT_JSAPI", orderId, orderNo, bd("20.00"), "TX-AFTERSALE-1");
        jdbcTemplate.update("""
                UPDATE biz_order SET paid_amount = 20.00, status = 'REFUNDING', cancel_type = 'AFTER_SALE_REFUND',
                       update_time = DATE_SUB(NOW(), INTERVAL 10 MINUTE)
                 WHERE id = ?
                """, orderId);
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(990702L));
    }

    @Test
    void refundingSelfInstantRefundWithinTwoMinuteBufferIsNotPreempted() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertSuccessPayment(990703L, "PAY-BUFFER-1", "WECHAT_JSAPI", orderId, orderNo, bd("20.00"), "TX-BUFFER-1");
        jdbcTemplate.update("""
                UPDATE biz_order SET paid_amount = 20.00, status = 'REFUNDING', cancel_type = 'SELF_INSTANT_REFUND',
                       update_time = NOW()
                 WHERE id = ?
                """, orderId);
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(990703L));
    }

    @Test
    void refundingSelfInstantRefundWithMultipleSuccessPaymentsAlertsWithoutBlindRefund(CapturedOutput output)
            throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        insertSuccessPayment(990704L, "PAY-AMB-1", "WECHAT_JSAPI", orderId, orderNo, bd("20.00"), "TX-AMB-1");
        insertSuccessPayment(990705L, "PAY-AMB-2", "WECHAT_APP", orderId, orderNo, bd("20.00"), "TX-AMB-2");
        jdbcTemplate.update("""
                UPDATE biz_order SET paid_amount = 20.00, status = 'REFUNDING', cancel_type = 'SELF_INSTANT_REFUND',
                       update_time = DATE_SUB(NOW(), INTERVAL 10 MINUTE)
                 WHERE id = ?
                """, orderId);
        assertEquals(0, compensationService.compensateLatePaidPaymentsWithoutRefund());
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals("SUCCESS", paymentStatus(990704L));
        assertEquals("SUCCESS", paymentStatus(990705L));
        assertTrue(output.getAll().contains("ALERT ambiguous refunding order"), "应打印歧义退款 ERROR 结构化告警");
        assertTrue(output.getAll().contains("orderId=" + orderId));
    }
}
