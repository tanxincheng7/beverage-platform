package com.beverage.platform.order.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.dto.OrderItemVo;
import com.beverage.platform.order.dto.OrderSummaryVo;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.mapper.OrderItemMapper;
import com.beverage.platform.order.mapper.OrderMapper;

/**
 * 订单查询与 VO 组装（门店归属校验在调用方/本服务内完成，防 IDOR）。
 */
@Service
public class OrderQueryService {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;

    public OrderQueryService(OrderMapper orderMapper, OrderItemMapper orderItemMapper) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
    }

    public Order requireOrder(Long orderId) {
        Order order = orderId == null ? null : orderMapper.selectById(orderId);
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }

    public List<OrderItem> loadItems(Long orderId) {
        return orderItemMapper.selectList(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getOrderId, orderId)
                .orderByAsc(OrderItem::getId));
    }

    public OrderSummaryVo summary(Order order) {
        return OrderSummaryVo.from(order);
    }

    public OrderDetailVo detail(Order order) {
        return toDetail(order, loadItems(order.getId()));
    }

    public OrderDetailVo detailById(Long orderId) {
        return detail(requireOrder(orderId));
    }

    /** 门店端订单列表（按当前门店过滤，防 IDOR） */
    public List<OrderSummaryVo> listStoreOrders(Long storeId, String status) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(Order::getStoreId, storeId);
        if (status != null && !status.isBlank()) {
            OrderStatus parsed;
            try {
                parsed = OrderStatus.valueOf(status.trim());
            } catch (IllegalArgumentException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "status 不合法");
            }
            wrapper.eq(Order::getStatus, parsed.name());
        }
        wrapper.orderByDesc(Order::getId);
        return orderMapper.selectList(wrapper).stream().map(OrderSummaryVo::from).toList();
    }

    /** 门店端订单详情：必须属于当前门店，否则 403 ORDER_403_001 */
    public OrderDetailVo storeDetail(Long orderId, Long currentStoreId) {
        Order order = requireOrder(orderId);
        if (!order.getStoreId().equals(currentStoreId)) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        return detail(order);
    }

    public OrderDetailVo toDetail(Order o, List<OrderItem> items) {
        List<OrderItemVo> itemVos = items.stream().map(OrderItemVo::from).toList();
        return new OrderDetailVo(o.getId(), o.getOrderNo(), o.getSource(), o.getStoreId(), o.getStoreName(),
                o.getUserId(), o.getSalesmanId(), o.getStatus(), o.getSettlementType(), o.getPayChannel(),
                o.getOfflineVerifyStatus(), o.getDeliveryType(), o.getWarehouseId(), o.getReceiverName(),
                o.getReceiverPhone(), o.getReceiverProvinceCode(), o.getReceiverCityCode(), o.getReceiverAddress(),
                o.getFreightTemplateId(), o.getFreightAmount(), o.getGoodsAmount(), o.getGiftRefAmount(),
                o.getTotalAmount(), o.getPaidAmount(), o.getRefundedAmount(), o.getCreditAccountId(),
                o.getCreditFrozenAmount(), o.getOwnerConfirmUserId(), o.getOwnerConfirmTime(), o.getOwnerConfirmIp(),
                o.getCancelType(), o.getCancelTime(), o.getCancelReason(), o.getLockExpireTime(), o.getPayTime(),
                o.getOfflineVerifyTime(), o.getPickTime(), o.getPickBy(), o.getShippedTime(), o.getAutoReceiveAt(),
                o.getReceivedTime(), o.getReassignSeq(), o.getPrintCount(), o.getLogisticsNo(), o.getDriverName(),
                o.getDriverPlate(), o.getDeliveryProofUrl(), o.getRemark(), o.getCreateTime(), o.getUpdateTime(),
                itemVos);
    }
}
