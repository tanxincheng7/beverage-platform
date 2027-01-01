package com.beverage.platform.common.spi;

import java.time.LocalDateTime;

/** 售后退货审核通过事件（在审核通过事务内同步发布，供佣金域提前原子锁回 AVAILABLE 流水） */
public record OrderReturnApprovedEvent(
        Long orderId,
        Long returnId,
        String returnType,
        LocalDateTime approvedAt) {
}
