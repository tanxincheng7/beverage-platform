package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.CancelType;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.ReturnStatus;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.entity.ReturnOrder;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.order.mapper.ReturnOrderMapper;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 老板取消/自助秒退事务处理器（CAS 状态流转 + 释放锁定库存；线上支付秒退进入 REFUNDING，禁止回滚）。
 * 原路退款 SPI 由外层非事务 OrderCancelService 在事务提交后调用（禁止事务内发起外部调用）。
 */
@Service
public class OrderCancelTxProcessor {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;
    private final WarehouseStockFacade warehouseStockFacade;
    private final ObjectProvider<CreditOrderSpi> creditSpiProvider;
    private final ReturnOrderMapper returnOrderMapper;

    public OrderCancelTxProcessor(OrderMapper orderMapper,
                                  OrderQueryService orderQueryService,
                                  WarehouseStockFacade warehouseStockFacade,
                                  ObjectProvider<CreditOrderSpi> creditSpiProvider,
                                  ReturnOrderMapper returnOrderMapper) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
        this.warehouseStockFacade = warehouseStockFacade;
        this.creditSpiProvider = creditSpiProvider;
        this.returnOrderMapper = returnOrderMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderCancelOutcome cancelByOwner(long orderId, long currentStoreId, long ownerUserId) {
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getStoreId().equals(currentStoreId)) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        OrderStatus status = OrderStatus.valueOf(order.getStatus());
        LocalDateTime now = LocalDateTime.now();
        switch (status) {
            case WAIT_PAY, WAIT_OWNER_CONFIRM -> {
                if (status == OrderStatus.WAIT_PAY
                        && PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())
                        && OfflineVerifyStatus.WAIT_VERIFY.name().equals(order.getOfflineVerifyStatus())) {
                    throw new BizException(OrderErrorCode.STATUS_INVALID, "对公转账回单待财务核销，暂不可取消订单");
                }
                int affected = casStatus(order, status, OrderStatus.CANCELLED, now, CancelType.USER_CANCEL, ownerUserId);
                if (affected != 1) {
                    throw statusRaceError(orderId);
                }
                releaseStock(order, order.getOrderNo() + ":cancel", ownerUserId);
                return new OrderCancelOutcome(false, null);
            }
            case PAID_WAIT_PICK -> {
                if (PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())
                        && OfflineVerifyStatus.VERIFIED.name().equals(order.getOfflineVerifyStatus())) {
                    throw new BizException(OrderErrorCode.OFFLINE_VERIFIED_FORBIDDEN_CANCEL);
                }
                Long blockingReturns = returnOrderMapper.selectCount(new LambdaQueryWrapper<ReturnOrder>()
                        .eq(ReturnOrder::getOrderId, orderId)
                        .in(ReturnOrder::getStatus, ReturnStatus.PENDING.name(),
                                ReturnStatus.APPROVED.name(), ReturnStatus.GOODS_RECEIVED.name(),
                                ReturnStatus.COMPLETED.name()));
                BigDecimal refunded = order.getRefundedAmount();
                boolean hasRefunded = refunded != null && refunded.compareTo(BigDecimal.ZERO) > 0;
                if (hasRefunded || (blockingReturns != null && blockingReturns > 0)) {
                    throw new BizException(OrderErrorCode.STATUS_INVALID,
                            "订单存在售后记录或已发生售后退款，暂不可自助取消，请走后台售后处理");
                }
                if (SettlementType.CREDIT.name().equals(order.getSettlementType())) {
                    CreditOrderSpi creditSpi = creditSpiProvider.getIfAvailable();
                    if (creditSpi == null) {
                        throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION);
                    }
                    int affected = casStatus(order, status, OrderStatus.CANCELLED, now,
                            CancelType.SELF_INSTANT_REFUND, ownerUserId);
                    if (affected != 1) {
                        throw statusRaceError(orderId);
                    }
                    releaseStock(order, order.getOrderNo() + ":cancel", ownerUserId);
                    creditSpi.releaseFrozen(orderId, CancelType.SELF_INSTANT_REFUND.name());
                    return new OrderCancelOutcome(false, null);
                }
                int affected = casStatus(order, status, OrderStatus.REFUNDING, now,
                        CancelType.SELF_INSTANT_REFUND, ownerUserId);
                if (affected != 1) {
                    throw statusRaceError(orderId);
                }
                releaseStock(order, order.getOrderNo() + ":cancel", ownerUserId);
                OrderRefundRequest refund = new OrderRefundRequest(orderId, order.getOrderNo(),
                        order.getOrderNo() + ":cancel", order.getPaidAmount(), order.getPayChannel(),
                        CancelType.SELF_INSTANT_REFUND.name());
                return new OrderCancelOutcome(true, refund);
            }
            case PICKING, SHIPPED, RECEIVED, COMPLETED, REFUNDING, REFUNDED ->
                    throw new BizException(OrderErrorCode.PICKING_FORBIDDEN_CANCEL);
            default -> throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
    }

    private int casStatus(Order order, OrderStatus from, OrderStatus to, LocalDateTime now,
                          CancelType cancelType, Long operator) {
        return orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, order.getId())
                .eq(Order::getStatus, from.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, to.name())
                .set(Order::getCancelType, cancelType.name())
                .set(Order::getCancelTime, now)
                .set(Order::getUpdateBy, operator)
                .setSql("version = version + 1"));
    }

    private void releaseStock(Order order, String releaseBizNo, Long operatorId) {
        List<OrderItem> items = orderQueryService.loadItems(order.getId());
        List<StockItem> stockItems = OrderItemSupport.toStockItems(items);
        if (order.getWarehouseId() != null && !stockItems.isEmpty()) {
            warehouseStockFacade.releaseStocks(order.getWarehouseId(), stockItems, releaseBizNo, operatorId);
        }
    }

    private BizException statusRaceError(long orderId) {
        Order latest = orderMapper.selectById(orderId);
        if (latest != null && OrderStatus.PICKING.name().equals(latest.getStatus())) {
            return new BizException(OrderErrorCode.PICKING_FORBIDDEN_CANCEL);
        }
        return new BizException(OrderErrorCode.STATUS_INVALID);
    }
}
