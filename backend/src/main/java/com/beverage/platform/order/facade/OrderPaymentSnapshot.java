package com.beverage.platform.order.facade;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 供 Task 1.5 payment 模块读取的订单支付快照。
 */
public record OrderPaymentSnapshot(
        Long orderId,
        String orderNo,
        Long storeId,
        String status,
        String settlementType,
        String payChannel,
        String offlineVerifyStatus,
        BigDecimal goodsAmount,
        BigDecimal freightAmount,
        BigDecimal totalAmount,
        BigDecimal paidAmount,
        LocalDateTime lockExpireTime) {
}
