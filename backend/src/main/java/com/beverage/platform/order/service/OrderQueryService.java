package com.beverage.platform.order.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.enums.DeliveryType;
import com.beverage.platform.common.enums.OrderSource;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.util.PageUtils;
import com.beverage.platform.order.dto.AdminOrderSummaryVo;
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

    /** 后台订单分页列表（只读；手机号脱敏，按 id 倒序展示最新订单） */
    public PageResultVo<AdminOrderSummaryVo> pageAdminOrders(String orderNo, Long storeId, String status,
                                                             String deliveryType, String settlementType,
                                                             Boolean isProxyOrder, LocalDateTime startTime,
                                                             LocalDateTime endTime, Integer page, Integer size) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "开始时间不得晚于结束时间");
        }
        String statusValue = parseEnum(OrderStatus.values(), status, "status");
        String deliveryTypeValue = parseEnum(DeliveryType.values(), deliveryType, "deliveryType");
        String settlementTypeValue = parseEnum(SettlementType.values(), settlementType, "settlementType");
        int p = PageUtils.normalizePage(page);
        int s = PageUtils.normalizeSize(size);
        LambdaQueryWrapper<Order> wrapper = adminOrderWrapper(orderNo, storeId, statusValue, deliveryTypeValue,
                settlementTypeValue, isProxyOrder, startTime, endTime);
        Long total = orderMapper.selectCount(wrapper);
        List<Order> rows = orderMapper.selectList(wrapper
                .orderByDesc(Order::getCreateTime)
                .orderByDesc(Order::getId)
                .last("LIMIT " + PageUtils.offset(p, s) + "," + s));
        return new PageResultVo<>(rows.stream().map(AdminOrderSummaryVo::from).toList(),
                total == null ? 0 : total, p, s);
    }

    private LambdaQueryWrapper<Order> adminOrderWrapper(String orderNo, Long storeId, String status,
                                                        String deliveryType, String settlementType,
                                                        Boolean isProxyOrder, LocalDateTime startTime,
                                                        LocalDateTime endTime) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        if (orderNo != null && !orderNo.isBlank()) {
            wrapper.like(Order::getOrderNo, escapeLike(orderNo.trim()));
        }
        if (storeId != null) {
            wrapper.eq(Order::getStoreId, storeId);
        }
        if (status != null) {
            wrapper.eq(Order::getStatus, status);
        }
        if (deliveryType != null) {
            wrapper.eq(Order::getDeliveryType, deliveryType);
        }
        if (settlementType != null) {
            wrapper.eq(Order::getSettlementType, settlementType);
        }
        if (Boolean.TRUE.equals(isProxyOrder)) {
            wrapper.eq(Order::getSource, OrderSource.ASSISTED.name());
        } else if (Boolean.FALSE.equals(isProxyOrder)) {
            wrapper.ne(Order::getSource, OrderSource.ASSISTED.name());
        }
        if (startTime != null) {
            wrapper.ge(Order::getCreateTime, startTime);
        }
        if (endTime != null) {
            wrapper.le(Order::getCreateTime, endTime);
        }
        return wrapper;
    }

    /** 转义 LIKE 通配符，避免 orderNo 中的 % / _ / \ 被当作通配模式放大查询范围 */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static <E extends Enum<E>> String parseEnum(E[] values, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        for (E value : values) {
            if (value.name().equals(trimmed)) {
                return trimmed;
            }
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, field + " 不合法");
    }

    /** 门店端订单分页列表（补充分页能力；严格按当前门店过滤，防跨店 IDOR） */
    public PageResultVo<OrderSummaryVo> pageStoreOrders(Long storeId, String status, Integer page, Integer size) {
        String statusValue = parseEnum(OrderStatus.values(), status, "status");
        int p = PageUtils.normalizePage(page);
        int s = PageUtils.normalizeSize(size);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<Order>()
                .eq(Order::getStoreId, storeId);
        if (statusValue != null) {
            wrapper.eq(Order::getStatus, statusValue);
        }
        Long total = orderMapper.selectCount(wrapper);
        List<Order> rows = orderMapper.selectList(wrapper
                .orderByDesc(Order::getId)
                .last("LIMIT " + PageUtils.offset(p, s) + "," + s));
        return new PageResultVo<>(rows.stream().map(OrderSummaryVo::from).toList(),
                total == null ? 0 : total, p, s);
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
