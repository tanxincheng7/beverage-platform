package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DeliverySlipVo(
        Long orderId, String orderNo, Integer printCount, LocalDateTime printedAt, String storeName,
        String receiverName, String receiverPhone, String receiverAddress, String deliveryType,
        Long warehouseId, String warehouseName, List<DeliverySlipItemVo> items, BigDecimal goodsAmount,
        BigDecimal freightAmount, BigDecimal giftRefAmount, BigDecimal totalAmount, Long salesmanId,
        String driverName, String driverPlate, String logisticsNo, String remark, LocalDateTime shippedAt,
        LocalDateTime createTime) {
}
