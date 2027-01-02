package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.common.enums.OrderSource;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.order.entity.Order;

/**
 * 后台订单分页列表项：收货手机号统一脱敏，不返回任何明文手机号。
 */
public record AdminOrderSummaryVo(
        Long id,
        String orderNo,
        String source,
        boolean proxyOrder,
        String status,
        String settlementType,
        String deliveryType,
        String payChannel,
        String offlineVerifyStatus,
        Long storeId,
        String storeName,
        Long warehouseId,
        Long salesmanId,
        String receiverName,
        String receiverPhoneMasked,
        BigDecimal goodsAmount,
        BigDecimal freightAmount,
        BigDecimal totalAmount,
        BigDecimal paidAmount,
        BigDecimal refundedAmount,
        BigDecimal giftRefAmount,
        LocalDateTime lockExpireTime,
        LocalDateTime shippedTime,
        LocalDateTime createTime) {

    public static AdminOrderSummaryVo from(Order o) {
        return new AdminOrderSummaryVo(o.getId(), o.getOrderNo(), o.getSource(),
                OrderSource.ASSISTED.name().equals(o.getSource()), o.getStatus(), o.getSettlementType(),
                o.getDeliveryType(), o.getPayChannel(), o.getOfflineVerifyStatus(), o.getStoreId(),
                o.getStoreName(), o.getWarehouseId(), o.getSalesmanId(), o.getReceiverName(),
                MaskUtils.maskPhone(o.getReceiverPhone()), o.getGoodsAmount(), o.getFreightAmount(),
                o.getTotalAmount(), o.getPaidAmount(), o.getRefundedAmount(), o.getGiftRefAmount(),
                o.getLockExpireTime(), o.getShippedTime(), o.getCreateTime());
    }
}
