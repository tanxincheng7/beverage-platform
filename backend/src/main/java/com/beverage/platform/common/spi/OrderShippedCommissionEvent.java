package com.beverage.platform.common.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单出库发货事件（佣金计提快照数据源；全部金额来自订单后端快照，不信任前端）。
 */
public record OrderShippedCommissionEvent(
        Long orderId,
        String orderNo,
        Long storeId,
        Long storeOwnerUserId,
        Long buyerUserId,
        Long salesmanId,
        String settlementType,
        String payChannel,
        BigDecimal goodsAmount,
        BigDecimal freightAmount,
        BigDecimal totalAmount,
        LocalDateTime shippedAt,
        LocalDateTime afterSaleExpireAt,
        java.util.List<OrderShippedCommissionItem> items,
        BigDecimal preShipReturnedMain) {

    /** 兼容旧调用：未透传出库前已完结未出库退货净额时按 0.00 处理 */
    public OrderShippedCommissionEvent(Long orderId, String orderNo, Long storeId, Long storeOwnerUserId,
                                       Long buyerUserId, Long salesmanId, String settlementType, String payChannel,
                                       BigDecimal goodsAmount, BigDecimal freightAmount, BigDecimal totalAmount,
                                       LocalDateTime shippedAt, LocalDateTime afterSaleExpireAt,
                                       java.util.List<OrderShippedCommissionItem> items) {
        this(orderId, orderNo, storeId, storeOwnerUserId, buyerUserId, salesmanId, settlementType, payChannel,
                goodsAmount, freightAmount, totalAmount, shippedAt, afterSaleExpireAt, items, null);
    }
}
