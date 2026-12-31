package com.beverage.platform.order.service;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.facade.OrderMaintenanceFacade;
import com.beverage.platform.order.mapper.OrderMapper;

/**
 * 订单定时维护（供 job 模块定时调度调用）：
 * - autoReceiveExpiredOrders：非事务外层分批 LIMIT 100 拉取到期单，每单独立短事务 CAS SHIPPED → RECEIVED；
 * - cancelExpiredOrders：非事务外层逐单独立短事务 CAS → CANCELLED 并释放锁定库存，提交后事务外尽力调用
 *   OrderPaymentCancellationHook；跳过对公待财务核销（OFFLINE_TRANSFER + WAIT_VERIFY）订单。
 */
@Service
public class OrderMaintenanceService implements OrderMaintenanceFacade {

    private static final Logger log = LoggerFactory.getLogger(OrderMaintenanceService.class);
    private static final int AUTO_RECEIVE_BATCH_SIZE = 100;
    private static final int AUTO_RECEIVE_MAX_ROUNDS = 1000;

    private final OrderMapper orderMapper;
    private final OrderTimeoutCancelTxService timeoutCancelTxService;
    private final OrderAutoReceiveTxService autoReceiveTxService;
    private final ObjectProvider<OrderPaymentCancellationHook> cancellationHookProvider;

    public OrderMaintenanceService(OrderMapper orderMapper,
                                   OrderTimeoutCancelTxService timeoutCancelTxService,
                                   OrderAutoReceiveTxService autoReceiveTxService,
                                   ObjectProvider<OrderPaymentCancellationHook> cancellationHookProvider) {
        this.orderMapper = orderMapper;
        this.timeoutCancelTxService = timeoutCancelTxService;
        this.autoReceiveTxService = autoReceiveTxService;
        this.cancellationHookProvider = cancellationHookProvider;
    }

    /**
     * 非事务外层：按 id ASC + id > lastId 游标分批 LIMIT 100 拉取到期单，逐单独立短事务自动收货。
     * 游标保证即使浅层存在单条永久失败的脏单也不会反复重试并饿死后续到期单；单笔异常不拖垮整批。
     */
    @Override
    public int autoReceiveExpiredOrders(LocalDateTime now) {
        int received = 0;
        long lastId = 0L;
        for (int round = 0; round < AUTO_RECEIVE_MAX_ROUNDS; round++) {
            List<Order> batch = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                    .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                    .isNotNull(Order::getAutoReceiveAt)
                    .le(Order::getAutoReceiveAt, now)
                    .gt(Order::getId, lastId)
                    .orderByAsc(Order::getId)
                    .last("LIMIT " + AUTO_RECEIVE_BATCH_SIZE));
            if (batch.isEmpty()) {
                break;
            }
            lastId = batch.get(batch.size() - 1).getId();
            for (Order order : batch) {
                try {
                    if (autoReceiveTxService.autoReceive(order.getId(), now)) {
                        received++;
                    }
                } catch (RuntimeException e) {
                    log.warn("auto receive failed orderId={} error={}", order.getId(), e.getClass().getSimpleName());
                }
            }
            if (batch.size() < AUTO_RECEIVE_BATCH_SIZE) {
                break;
            }
        }
        return received;
    }

    /** 非事务外层：逐单独立短事务取消，提交后在事务外调用关单钩子（严禁在事务内发起渠道 HTTP） */
    @Override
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
