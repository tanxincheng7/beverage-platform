package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.order.facade.OrderPaymentFacade;

import tools.jackson.databind.JsonNode;

/**
 * 线上支付订单自助秒退：事务内 REFUNDING + 释放锁定库存，事务提交后调用 OrderRefundTriggerSpi；
 * markRefundCompleted 后置 REFUNDED。
 */
class OrderRefundSpiIntegrationTest extends OrderIntegrationTestSupport {

    @Autowired
    private OrderRefundTriggerSpi refundTriggerSpi;

    @BeforeEach
    void resetRefundSpi() {
        Mockito.reset(refundTriggerSpi);
    }

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;

    @Test
    void paidOnlineCancelTriggersRefundSpiAfterCommitAndNeverRevertsStatus() throws Exception {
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
        orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", bd("20.00"), "T-R1");

        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        JsonNode data = parse(cancelled.body()).path("data");
        assertEquals("REFUNDING", data.path("status").asText());
        assertEquals("SELF_INSTANT_REFUND", data.path("cancelType").asText());
        assertEquals("20.00", data.path("paidAmount").asText());
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8900), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, 8900), "available_qty"));

        ArgumentCaptor<OrderRefundRequest> captor = ArgumentCaptor.forClass(OrderRefundRequest.class);
        verify(refundTriggerSpi, times(1)).triggerRefund(captor.capture());
        OrderRefundRequest request = captor.getValue();
        assertEquals(orderId, request.orderId());
        assertEquals(orderNo, request.orderNo());
        assertEquals(orderNo + ":cancel", request.refundBizNo());
        assertEquals(0, request.amount().compareTo(new BigDecimal("20.00")));
        assertEquals("WECHAT_JSAPI", request.payChannel());
        assertEquals("SELF_INSTANT_REFUND", request.reason());

        // 退款完成回调 → REFUNDED；严禁回滚为 PAID_WAIT_PICK / PICKING
        orderPaymentFacade.markRefundCompleted(orderId, bd("20.00"));
        JsonNode refunded = parse(get("/api/v1/store/orders/" + orderId, ownerToken).body()).path("data");
        assertEquals("REFUNDED", refunded.path("status").asText());
        assertEquals("20.00", refunded.path("refundedAmount").asText());
        assertTrue(!"PAID_WAIT_PICK".equals(refunded.path("status").asText())
                && !"PICKING".equals(refunded.path("status").asText()));
        verify(refundTriggerSpi, times(1)).triggerRefund(org.mockito.ArgumentMatchers.any());
    }
}
