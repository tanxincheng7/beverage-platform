package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * Task 1.4 退款 SPI 联调（Task 1.5 起接入真实 OrderRefundTriggerSpi 实现）：
 * 线上支付订单自助秒退：事务内 REFUNDING + 释放锁定库存 → 事务提交后真实 SPI 落 biz_refund_record(PENDING)
 * 并事务外调用渠道退款（WireMock 真签名）→ 返回 PROCESSING 时订单保持 REFUNDING；
 * markRefundCompleted 后置 REFUNDED。
 */
class OrderRefundSpiIntegrationTest extends OrderIntegrationTestSupport {

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;

    @Test
    void paidOnlineCancelTriggersRefundSpiAfterCommitAndNeverRevertsStatus() throws Exception {
        PaymentTestEnvironment.resetWireMock();
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9681, "13900009681", "门店老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8900, "退款饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8900, 10, 0, 10, 0);
        String ownerToken = loginAndGetToken("13900009681");

        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8900, 2), "OWN_DELIVERY", "WECHAT_JSAPI", null, "20.00"), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode createdData = parse(created.body()).path("data");
        long orderId = createdData.path("id").asLong();
        String orderNo = createdData.path("orderNo").asText();
        // 模拟已成功入账的微信支付单（订单侧只关心 SPI 调用、退款单落库与退款完成回写）
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record (id, payment_no, order_id, order_no, store_id, biz_type, channel, amount,
                    status, transaction_id, out_trade_no, offline_verify_status, refunded_amount, idempotent_key)
                VALUES (990101, 'PAY990101', ?, ?, 9301, 'ORDER', 'WECHAT_JSAPI', 20.00, 'SUCCESS', 'TXN-990101',
                    'PAY990101', 'NOT_REQUIRED', 0.00, ?)
                """, orderId, orderNo, "pay:" + orderNo + ":WECHAT_JSAPI:1");
        orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", bd("20.00"), "TXN-990101");
        // WireMock 退款接口：强校验商户 Authorization 签名，返回平台签名的 PROCESSING 应答
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-990101\",\"out_refund_no\":\"" + orderNo + ":cancel\",\"status\":\"PROCESSING\","
                        + "\"amount\":{\"total\":2000,\"refund\":2000}}");

        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        JsonNode data = parse(cancelled.body()).path("data");
        assertEquals("REFUNDING", data.path("status").asText());
        assertEquals("SELF_INSTANT_REFUND", data.path("cancelType").asText());
        assertEquals("20.00", data.path("paidAmount").asText());
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8900), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, 8900), "available_qty"));

        // 真实 OrderRefundTriggerSpi：退款单已落库并已由 WireMock 退款（真签名通过）推进为 PROCESSING
        Map<String, Object> refundRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_refund_record WHERE order_id = ?", orderId);
        assertEquals("PROCESSING", refundRow.get("status"));
        assertEquals(990101L, ((Number) refundRow.get("payment_id")).longValue());
        assertEquals(orderNo, refundRow.get("order_no"));
        assertEquals(orderNo + ":cancel", refundRow.get("out_refund_no"));
        assertEquals("RF-990101", refundRow.get("third_refund_id"));
        assertEquals("ORDER_CANCEL", refundRow.get("biz_type"));
        assertEquals("ORIGINAL", refundRow.get("refund_type"));
        assertEquals("WECHAT_JSAPI", refundRow.get("channel"));
        assertEquals(0, new BigDecimal("20.00").compareTo((BigDecimal) refundRow.get("refund_amount")));
        assertEquals("order:instant-refund:" + orderId, refundRow.get("idempotent_key"));
        assertEquals("SELF_INSTANT_REFUND", refundRow.get("reason"));

        // 退款完成回调 → REFUNDED；严禁回滚为 PAID_WAIT_PICK / PICKING
        orderPaymentFacade.markRefundCompleted(orderId, bd("20.00"));
        JsonNode refunded = parse(get("/api/v1/store/orders/" + orderId, ownerToken).body()).path("data");
        assertEquals("REFUNDED", refunded.path("status").asText());
        assertEquals("20.00", refunded.path("refundedAmount").asText());
        assertTrue(!"PAID_WAIT_PICK".equals(refunded.path("status").asText())
                && !"PICKING".equals(refunded.path("status").asText()));
    }
}
