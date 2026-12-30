package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record AssistedOrderVo(
        Long orderId, String orderNo, String status, String settlementType, BigDecimal totalAmount,
        LocalDateTime lockExpireTime, String shareToken, String miniProgramPath) {
}
