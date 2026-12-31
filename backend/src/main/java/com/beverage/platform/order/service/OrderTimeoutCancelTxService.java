package com.beverage.platform.order.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.CancelType;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 超时关单单笔独立事务（供 OrderMaintenanceService 非事务循环逐单调用，保证提交后可在事务外调用关单钩子）。
 */
@Service
public class OrderTimeoutCancelTxService {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;
    private final WarehouseStockFacade warehouseStockFacade;

    public OrderTimeoutCancelTxService(OrderMapper orderMapper, OrderQueryService orderQueryService,
                                       WarehouseStockFacade warehouseStockFacade) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
        this.warehouseStockFacade = warehouseStockFacade;
    }

    /** 单笔超时关单：事务内重新校验状态/过期/待核销跳过，CAS → CANCELLED 并释放锁定库存 */
    @Transactional
    public boolean expireCancel(Long orderId, LocalDateTime now) {
        Order order = orderQueryService.requireOrder(orderId);
        if (!OrderStatus.WAIT_PAY.name().equals(order.getStatus())
                && !OrderStatus.WAIT_OWNER_CONFIRM.name().equals(order.getStatus())) {
            return false;
        }
        if (order.getLockExpireTime() == null || order.getLockExpireTime().isAfter(now)) {
            return false;
        }
        if (PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())
                && OfflineVerifyStatus.WAIT_VERIFY.name().equals(order.getOfflineVerifyStatus())) {
            return false;
        }
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, order.getStatus())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.CANCELLED.name())
                .set(Order::getCancelType, CancelType.TIMEOUT_CANCEL.name())
                .set(Order::getCancelTime, now)
                .setSql("version = version + 1"));
        if (affected != 1) {
            return false;
        }
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        List<StockItem> stockItems = OrderItemSupport.toStockItems(items);
        if (order.getWarehouseId() != null && !stockItems.isEmpty()) {
            warehouseStockFacade.releaseStocks(order.getWarehouseId(), stockItems, order.getOrderNo() + ":cancel", null);
        }
        return true;
    }
}
