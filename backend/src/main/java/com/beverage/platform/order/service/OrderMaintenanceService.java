package com.beverage.platform.order.service;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.mapper.OrderMapper;

/**
 * 订单定时维护（供后续 job 模块调度）：
 * - autoReceiveExpiredOrders：SHIPPED 且 auto_receive_at <= now 逐单 CAS → RECEIVED；
 * - cancelExpiredOrders：非事务循环 + 每单独立短事务 CAS → CANCELLED 并释放锁定库存；每单提交成功后在事务外
 *   尽力调用 OrderPaymentCancellationHook 关闭渠道侧未支付预支付单（异常仅告警不中断其他订单）；
 *   跳过对公待财务核销（OFFLINE_TRANSFER + WAIT_VERIFY）订单，防止核销前误关单。
 */
@Service
public class OrderMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(OrderMaintenanceService.class);

    private final OrderMapper orderMapper;
    private final OrderTimeoutCancelTxService timeoutCancelTxService;
    private final ObjectProvider<OrderPaymentCancellationHook> cancellationHookProvider;

    public OrderMaintenanceService(OrderMapper orderMapper,
                                   OrderTimeoutCancelTxService timeoutCancelTxService,
                                   ObjectProvider<OrderPaymentCancellationHook> cancellationHookProvider) {
        this.orderMapper = orderMapper;
        this.timeoutCancelTxService = timeoutCancelTxService;
        this.cancellationHookProvider = cancellationHookProvider;
    }

    @Transactional
    public int autoReceiveExpiredOrders(LocalDateTime now) {
        List<Order> candidates = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                .isNotNull(Order::getAutoReceiveAt)
                .le(Order::getAutoReceiveAt, now));
        int received = 0;
        for (Order order : candidates) {
            int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                    .eq(Order::getVersion, order.getVersion())
                    .set(Order::getStatus, OrderStatus.RECEIVED.name())
                    .set(Order::getReceivedTime, now)
                    .setSql("version = version + 1"));
            if (affected == 1) {
                received++;
            }
        }
        return received;
    }

    /** 非事务外层：逐单独立短事务取消，提交后在事务外调用关单钩子（严禁在事务内发起渠道 HTTP） */
    public int cancelExpiredOrders(LocalDateTime now) {
        List<Order> candidates = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .in(Order::getStatus, OrderStatus.WAIT_PAY.name(), OrderStatus.WAIT_OWNER_CONFIRM.name())
                .isNotNull(Order::getLockExpireTime)
                .le(Order::getLockExpireTime, now)
                .and(w -> w.ne(Order::getPayChannel, PaymentChannel.OFFLINE_TRANSFER.name())
                        .or().ne(Order::getOfflineVerifyStatus, OfflineVerifyStatus.WAIT_VERIFY.name())));
        int cancelled = 0;
        for (Order order : candidates) {
            boolean done;
            try {
                done = timeoutCancelTxService.expireCancel(order.getId(), now);
            } catch (RuntimeException e) {
                log.warn("timeout cancel failed orderId={} error={}", order.getId(), e.getClass().getSimpleName());
                continue;
            }
            if (!done) {
                continue;
            }
            cancelled++;
            OrderPaymentCancellationHook hook = cancellationHookProvider.getIfAvailable();
            if (hook != null) {
                try {
                    hook.onOrderCancelled(order.getId());
                } catch (RuntimeException e) {
                    log.error("timeout cancel hook failed orderId={} error={}", order.getId(), e.getMessage());
                }
            }
        }
        return cancelled;
    }
}
