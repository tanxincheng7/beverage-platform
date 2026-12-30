package com.beverage.platform.order.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
 * 订单定时维护（供后续 job 模块调度）：
 * - autoReceiveExpiredOrders：SHIPPED 且 auto_receive_at <= now 逐单 CAS → RECEIVED；
 * - cancelExpiredOrders：WAIT_PAY / WAIT_OWNER_CONFIRM 且 lock_expire_time <= now 逐单 CAS → CANCELLED 并释放锁定库存；
 *   跳过对公待财务核销（OFFLINE_TRANSFER + WAIT_VERIFY）订单，防止核销前误关单。
 */
@Service
public class OrderMaintenanceService {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;
    private final WarehouseStockFacade warehouseStockFacade;

    public OrderMaintenanceService(OrderMapper orderMapper,
                                   OrderQueryService orderQueryService,
                                   WarehouseStockFacade warehouseStockFacade) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
        this.warehouseStockFacade = warehouseStockFacade;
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

    @Transactional
    public int cancelExpiredOrders(LocalDateTime now) {
        List<Order> candidates = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                .in(Order::getStatus, OrderStatus.WAIT_PAY.name(), OrderStatus.WAIT_OWNER_CONFIRM.name())
                .isNotNull(Order::getLockExpireTime)
                .le(Order::getLockExpireTime, now)
                .and(w -> w.ne(Order::getPayChannel, PaymentChannel.OFFLINE_TRANSFER.name())
                        .or().ne(Order::getOfflineVerifyStatus, OfflineVerifyStatus.WAIT_VERIFY.name())));
        int cancelled = 0;
        for (Order order : candidates) {
            int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                    .eq(Order::getId, order.getId())
                    .eq(Order::getStatus, order.getStatus())
                    .eq(Order::getVersion, order.getVersion())
                    .set(Order::getStatus, OrderStatus.CANCELLED.name())
                    .set(Order::getCancelType, CancelType.TIMEOUT_CANCEL.name())
                    .set(Order::getCancelTime, now)
                    .setSql("version = version + 1"));
            if (affected != 1) {
                continue;
            }
            List<OrderItem> items = orderQueryService.loadItems(order.getId());
            List<StockItem> stockItems = OrderItemSupport.toStockItems(items);
            if (order.getWarehouseId() != null && !stockItems.isEmpty()) {
                warehouseStockFacade.releaseStocks(order.getWarehouseId(), stockItems,
                        order.getOrderNo() + ":cancel", null);
            }
            cancelled++;
        }
        return cancelled;
    }
}
