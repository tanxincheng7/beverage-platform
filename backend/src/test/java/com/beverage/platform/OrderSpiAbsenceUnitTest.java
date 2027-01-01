package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreLastOrderUpdater;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.dto.ShipRequest;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.order.mapper.ReturnOrderMapper;
import com.beverage.platform.order.service.OrderCancelOutcome;
import com.beverage.platform.order.service.OrderCancelService;
import com.beverage.platform.order.service.OrderCancelTxProcessor;
import com.beverage.platform.order.service.OrderFulfillmentService;
import com.beverage.platform.order.service.OrderQueryService;
import com.beverage.platform.warehouse.facade.WarehouseFacade;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 生产环境不存在 CreditOrderSpi / OrderRefundTriggerSpi 实现时的 fail-closed 行为：
 * - 赊销确认、赊销取消、赊销出库均抛 COMMON_400_003 且不做任何状态/库存变更；
 * - 线上秒退无退款 SPI 或 SPI 调用失败时保持事务内已落库的 REFUNDING，仅返回订单详情。
 */
class OrderSpiAbsenceUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void creditConfirmFailsClosedWhenCreditOrderSpiMissing() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        OrderQueryService orderQueryService = mock(OrderQueryService.class);
        WarehouseFacade warehouseFacade = mock(WarehouseFacade.class);
        WarehouseStockFacade stockFacade = mock(WarehouseStockFacade.class);
        StoreContextProvider storeContextProvider = mock(StoreContextProvider.class);
        StoreLastOrderUpdater lastOrderUpdater = mock(StoreLastOrderUpdater.class);
        ObjectProvider<CreditOrderSpi> creditProvider = mock(ObjectProvider.class);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        Order order = new Order();
        order.setId(1L);
        order.setOrderNo("ORD1");
        order.setStoreId(9301L);
        order.setSource("ASSISTED");
        order.setSettlementType("CREDIT");
        order.setStatus("WAIT_OWNER_CONFIRM");
        order.setShareToken("token-1");
        order.setLockExpireTime(LocalDateTime.now().plusHours(1));
        order.setTotalAmount(new BigDecimal("10.00"));
        order.setVersion(0);

        when(orderQueryService.requireOrder(1L)).thenReturn(order);
        when(storeContextProvider.currentStoreContext()).thenReturn(
                new StoreContext(9681L, 9301L, "OWNER", "APPROVED", true, true));
        when(creditProvider.getIfAvailable()).thenReturn(null);

        OrderFulfillmentService service = new OrderFulfillmentService(orderMapper, orderQueryService,
                warehouseFacade, stockFacade, storeContextProvider, lastOrderUpdater, creditProvider,
                mock(ObjectProvider.class),
                mock(com.beverage.platform.customer.facade.StoreSnapshotFacade.class), jdbcTemplate);

        BizException ex = assertThrows(BizException.class,
                () -> service.confirmCredit(1L, "token-1", "127.0.0.1"));
        assertEquals("COMMON_400_003", ex.getErrorCode().code());
        verifyNoInteractions(orderMapper);
        verify(lastOrderUpdater, never()).updateLastOrderAt(anyLong(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creditShipFailsClosedWhenCreditOrderSpiMissingWithoutStateChange() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        OrderQueryService orderQueryService = mock(OrderQueryService.class);
        WarehouseStockFacade stockFacade = mock(WarehouseStockFacade.class);
        ObjectProvider<CreditOrderSpi> creditProvider = mock(ObjectProvider.class);

        Order order = new Order();
        order.setId(2L);
        order.setOrderNo("ORD-SHIP");
        order.setStoreId(9301L);
        order.setSettlementType("CREDIT");
        order.setStatus("PICKING");
        order.setVersion(0);

        when(orderMapper.selectByIdForUpdate(2L)).thenReturn(order);
        when(creditProvider.getIfAvailable()).thenReturn(null);

        OrderFulfillmentService service = new OrderFulfillmentService(orderMapper, orderQueryService,
                mock(WarehouseFacade.class), stockFacade, mock(StoreContextProvider.class),
                mock(StoreLastOrderUpdater.class), creditProvider, mock(ObjectProvider.class),
                mock(com.beverage.platform.customer.facade.StoreSnapshotFacade.class), mock(JdbcTemplate.class));

        BizException ex = assertThrows(BizException.class,
                () -> service.ship(2L, new ShipRequest(null, null, null), 9680L));
        assertEquals("COMMON_400_003", ex.getErrorCode().code());
        verify(orderMapper, never()).update(any(), any());
        verify(stockFacade, never()).deductOutStocks(any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creditCancelFailsClosedWhenCreditOrderSpiMissing() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        OrderQueryService orderQueryService = mock(OrderQueryService.class);
        WarehouseStockFacade stockFacade = mock(WarehouseStockFacade.class);
        ObjectProvider<CreditOrderSpi> creditProvider = mock(ObjectProvider.class);

        Order order = new Order();
        order.setId(3L);
        order.setOrderNo("ORD-CANCEL");
        order.setStoreId(9301L);
        order.setSettlementType("CREDIT");
        order.setPayChannel("CREDIT");
        order.setStatus("PAID_WAIT_PICK");
        order.setVersion(0);

        ReturnOrderMapper returnOrderMapper = mock(ReturnOrderMapper.class);
        when(returnOrderMapper.selectCount(any())).thenReturn(0L);
        when(orderMapper.selectByIdForUpdate(3L)).thenReturn(order);
        when(creditProvider.getIfAvailable()).thenReturn(null);

        OrderCancelTxProcessor processor = new OrderCancelTxProcessor(orderMapper, orderQueryService, stockFacade,
                creditProvider, returnOrderMapper);

        BizException ex = assertThrows(BizException.class, () -> processor.cancelByOwner(3L, 9301L, 9681L));
        assertEquals("COMMON_400_003", ex.getErrorCode().code());
        verify(orderMapper, never()).update(any(), any());
        verify(stockFacade, never()).releaseStocks(any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void refundSpiMissingOrFailingKeepsRefundingAndReturnsOrderDetail() {
        StoreContextProvider storeContextProvider = mock(StoreContextProvider.class);
        OrderQueryService orderQueryService = mock(OrderQueryService.class);
        OrderCancelTxProcessor txProcessor = mock(OrderCancelTxProcessor.class);
        ObjectProvider<OrderRefundTriggerSpi> refundProvider = mock(ObjectProvider.class);

        Order order = new Order();
        order.setId(4L);
        order.setOrderNo("ORD-REFUND");
        order.setStoreId(9301L);

        OrderRefundRequest request = new OrderRefundRequest(4L, "ORD-REFUND", "ORD-REFUND:cancel",
                new BigDecimal("20.00"), "WECHAT_JSAPI", "SELF_INSTANT_REFUND");
        OrderCancelOutcome outcome = new OrderCancelOutcome(true, request);
        OrderDetailVo detail = mock(OrderDetailVo.class);

        when(storeContextProvider.currentStoreContext()).thenReturn(
                new StoreContext(9681L, 9301L, "OWNER", "APPROVED", true, true));
        when(orderQueryService.requireOrder(4L)).thenReturn(order);
        when(txProcessor.cancelByOwner(4L, 9301L, 9681L)).thenReturn(outcome);
        when(orderQueryService.detailById(4L)).thenReturn(detail);

        ObjectProvider<OrderPaymentCancellationHook> hookProvider = mock(ObjectProvider.class);
        OrderCancelService service = new OrderCancelService(storeContextProvider, orderQueryService, txProcessor,
                refundProvider, hookProvider);

        // 无 OrderRefundTriggerSpi 实现：不抛错，订单维持事务内已落库的 REFUNDING，直接返回当前详情
        when(refundProvider.getIfAvailable()).thenReturn(null);
        assertSame(detail, service.cancelByOwner(4L));

        // SPI 调用抛异常：捕获后仍返回详情，订单保持 REFUNDING 待退款重试
        OrderRefundTriggerSpi failingSpi = mock(OrderRefundTriggerSpi.class);
        doThrow(new RuntimeException("channel down")).when(failingSpi).triggerRefund(request);
        when(refundProvider.getIfAvailable()).thenReturn(failingSpi);
        assertSame(detail, service.cancelByOwner(4L));
        verify(failingSpi).triggerRefund(request);
    }
}
