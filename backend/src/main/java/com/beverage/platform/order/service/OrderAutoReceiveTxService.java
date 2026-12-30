package com.beverage.platform.order.service;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.mapper.OrderMapper;

/**
 * 自动收货单笔独立短事务（非事务外层分批 LIMIT 100 拉取，逐单短事务 CAS，单笔失败不影响其他到期单）。
 */
@Service
public class OrderAutoReceiveTxService {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;

    public OrderAutoReceiveTxService(OrderMapper orderMapper, OrderQueryService orderQueryService) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean autoReceive(Long orderId, LocalDateTime now) {
        Order order = orderQueryService.requireOrder(orderId);
        if (!OrderStatus.SHIPPED.name().equals(order.getStatus())) {
            return false;
        }
        if (order.getAutoReceiveAt() == null || order.getAutoReceiveAt().isAfter(now)) {
            return false;
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.RECEIVED.name())
                .set(Order::getReceivedTime, now)
                .setSql("version = version + 1"));
        return affected == 1;
    }
}
