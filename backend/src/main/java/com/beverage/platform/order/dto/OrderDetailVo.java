package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderDetailVo(
        Long id, String orderNo, String source, Long storeId, String storeName, Long userId, Long salesmanId,
        String status, String settlementType, String payChannel, String offlineVerifyStatus, String deliveryType,
        Long warehouseId, String receiverName, String receiverPhone, String receiverProvinceCode,
        String receiverCityCode, String receiverAddress, Long freightTemplateId, BigDecimal freightAmount,
        BigDecimal goodsAmount, BigDecimal giftRefAmount, BigDecimal totalAmount, BigDecimal paidAmount,
        BigDecimal refundedAmount, Long creditAccountId, BigDecimal creditFrozenAmount, Long ownerConfirmUserId,
        LocalDateTime ownerConfirmTime, String ownerConfirmIp, String cancelType, LocalDateTime cancelTime,
        String cancelReason, LocalDateTime lockExpireTime, LocalDateTime payTime, LocalDateTime offlineVerifyTime,
        LocalDateTime pickTime, Long pickBy, LocalDateTime shippedTime, LocalDateTime autoReceiveAt,
        LocalDateTime receivedTime, Integer reassignSeq, Integer printCount, String logisticsNo, String driverName,
        String driverPlate, String deliveryProofUrl, String remark, LocalDateTime createTime, LocalDateTime updateTime,
        List<OrderItemVo> items) {
}
