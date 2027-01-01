package com.beverage.platform.common.spi;

import java.time.LocalDateTime;

/** 售后退货申请被驳回/撤回事件（无其他在途退货时佣金域可恢复尚未产生冲销流水的 LOCKED_CLAWBACK 为 AVAILABLE） */
public record OrderReturnRejectedOrCancelledEvent(
        Long orderId,
        Long returnId,
        String status,
        LocalDateTime occurredAt) {
}
