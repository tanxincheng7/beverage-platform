package com.beverage.platform.common.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 线上售后退款成功事件（payment 渠道同步成功或异步回调/查单补偿在同一事务内发布给 order 模块）。
 */
public record ReturnRefundCompletedEvent(
        Long returnId,
        Long orderId,
        Long refundId,
        String bizType,
        BigDecimal refundAmount,
        LocalDateTime successTime) {
}
