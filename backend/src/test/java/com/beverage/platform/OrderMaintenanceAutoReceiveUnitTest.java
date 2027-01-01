package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.order.service.OrderAutoReceiveTxService;
import com.beverage.platform.order.service.OrderMaintenanceService;
import com.beverage.platform.order.service.OrderTimeoutCancelTxService;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/**
 * M4 红队优化：autoReceiveExpiredOrders 使用 id > lastId 游标分批——
 * 第 1 单失败不会拖垮同批其余到期单，也不会因浅层脏单反复重试而饿死后续批次到期单。
 */
class OrderMaintenanceAutoReceiveUnitTest {

    @BeforeAll
    static void initOrderTableInfo() {
        // 纯单元测试无 Spring/MyBatis 上下文：初始化 Lambda 列缓存，便于直接断言 wrapper 的 SQL 谓词
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Order.class);
    }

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
        ArgumentCaptor<Wrapper<Order>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper, times(2)).selectList(captor.capture());
        assertCursorWrappers(captor);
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
        ArgumentCaptor<Wrapper<Order>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(orderMapper, times(2)).selectList(captor.capture());
        assertCursorWrappers(captor);
    }

    /** 直接断言两轮查询 wrapper 均带 id 游标谓词：第一轮 id > 0，第二轮 id > 100（且 LIMIT 100 以防全量加载） */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void assertCursorWrappers(ArgumentCaptor<Wrapper<Order>> captor) {
        List<Wrapper<Order>> wrappers = captor.getAllValues();
        assertEquals(2, wrappers.size());
        var first = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Order>) wrappers.get(0);
        var second = (com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Order>) wrappers.get(1);
        assertTrue(first.getSqlSegment().contains("id >"), "第一轮必须带 id 游标谓词: " + first.getSqlSegment());
        assertTrue(second.getSqlSegment().contains("id >"), "第二轮必须带 id 游标谓词: " + second.getSqlSegment());
        assertTrue(first.getSqlSegment().contains("LIMIT 100"), "必须分批 LIMIT 100: " + first.getSqlSegment());
        assertTrue(first.getParamNameValuePairs().containsValue(0L), "第一轮游标起始值应为 0");
        assertTrue(second.getParamNameValuePairs().containsValue(100L), "第二轮游标值应推进到 100");
    }
}
