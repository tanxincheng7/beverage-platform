package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.order.entity.Order;

public record OrderSummaryVo(
        Long id, String orderNo, String status, String source, String settlementType, String deliveryType,
        Long storeId, Long warehouseId, BigDecimal goodsAmount, BigDecimal freightAmount, BigDecimal totalAmount,
        BigDecimal paidAmount, BigDecimal refundedAmount, BigDecimal giftRefAmount, String payChannel,
        String offlineVerifyStatus, LocalDateTime lockExpireTime, LocalDateTime shippedTime,
        LocalDateTime autoReceiveAt, String cancelType, LocalDateTime createTime) {

    public static OrderSummaryVo from(Order o) {
        return new OrderSummaryVo(o.getId(), o.getOrderNo(), o.getStatus(), o.getSource(), o.getSettlementType(),
                o.getDeliveryType(), o.getStoreId(), o.getWarehouseId(), o.getGoodsAmount(), o.getFreightAmount(),
                o.getTotalAmount(), o.getPaidAmount(), o.getRefundedAmount(), o.getGiftRefAmount(), o.getPayChannel(),
                o.getOfflineVerifyStatus(), o.getLockExpireTime(), o.getShippedTime(), o.getAutoReceiveAt(),
                o.getCancelType(), o.getCreateTime());
    }
}
