package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.order.service.OrderAutoReceiveTxService;
import com.beverage.platform.order.service.OrderMaintenanceService;
import com.beverage.platform.order.service.OrderTimeoutCancelTxService;

/**
 * M4 红队优化：autoReceiveExpiredOrders 使用 id > lastId 游标分批——
 * 第 1 单失败不会拖垮同批其余到期单，也不会因浅层脏单反复重试而饿死后续批次到期单。
 */
class OrderMaintenanceAutoReceiveUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void firstOrderFailureDoesNotStarveSameBatchOrNextBatch() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        OrderTimeoutCancelTxService timeoutCancelTxService = mock(OrderTimeoutCancelTxService.class);
        OrderAutoReceiveTxService autoReceiveTxService = mock(OrderAutoReceiveTxService.class);
        ObjectProvider<OrderPaymentCancellationHook> hookProvider = mock(ObjectProvider.class);

        List<Order> firstBatch = new ArrayList<>();
        for (long id = 1; id <= 100; id++) {
            Order order = new Order();
            order.setId(id);
            firstBatch.add(order);
        }
        Order nextBatchOrder = new Order();
        nextBatchOrder.setId(101L);
        when(orderMapper.selectList(any())).thenReturn(firstBatch, List.of(nextBatchOrder), List.of());
        LocalDateTime now = LocalDateTime.of(2026, 12, 30, 22, 0);
        when(autoReceiveTxService.autoReceive(anyLong(), eq(now))).thenAnswer(inv -> {
            long id = inv.getArgument(0);
            if (id == 1L) {
                throw new RuntimeException("simulated per-order failure");
            }
            return true;
        });

        OrderMaintenanceService service = new OrderMaintenanceService(orderMapper, timeoutCancelTxService,
                autoReceiveTxService, hookProvider);
        int received = service.autoReceiveExpiredOrders(now);

        // 第 1 单失败被隔离；同批 2..100（99 单）+ 下一批 101（1 单）均正常收货
        assertEquals(100, received);
        verify(autoReceiveTxService, times(101)).autoReceive(anyLong(), eq(now));
        verify(autoReceiveTxService).autoReceive(1L, now);
        verify(autoReceiveTxService).autoReceive(101L, now);
        verify(orderMapper, times(2)).selectList(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void allFirstBatchFailuresStillAdvanceCursorToNextBatch() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        OrderTimeoutCancelTxService timeoutCancelTxService = mock(OrderTimeoutCancelTxService.class);
        OrderAutoReceiveTxService autoReceiveTxService = mock(OrderAutoReceiveTxService.class);
        ObjectProvider<OrderPaymentCancellationHook> hookProvider = mock(ObjectProvider.class);

        List<Order> firstBatch = new ArrayList<>();
        for (long id = 1; id <= 100; id++) {
            Order order = new Order();
            order.setId(id);
            firstBatch.add(order);
        }
        Order nextBatchOrder = new Order();
        nextBatchOrder.setId(101L);
        when(orderMapper.selectList(any())).thenReturn(firstBatch, List.of(nextBatchOrder));
        LocalDateTime now = LocalDateTime.of(2026, 12, 30, 22, 0);
        when(autoReceiveTxService.autoReceive(anyLong(), eq(now))).thenAnswer(inv -> {
            long id = inv.getArgument(0);
            if (id <= 100L) {
                throw new RuntimeException("simulated failure");
            }
            return true;
        });

        OrderMaintenanceService service = new OrderMaintenanceService(orderMapper, timeoutCancelTxService,
                autoReceiveTxService, hookProvider);
        int received = service.autoReceiveExpiredOrders(now);

        // 首轮 100 单全部失败：旧实现 progressed==0 会直接 break 饿死后续单；游标实现必须推进到下一批
        assertEquals(1, received);
        verify(autoReceiveTxService).autoReceive(101L, now);
        verify(autoReceiveTxService, times(101)).autoReceive(anyLong(), eq(now));
        verify(orderMapper, times(2)).selectList(any());
    }
}
