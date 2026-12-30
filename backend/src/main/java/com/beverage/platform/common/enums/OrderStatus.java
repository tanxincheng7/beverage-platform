package com.beverage.platform.common.enums;

/**
 * 订单状态（docs/02 §5.1 状态机）
 */
public enum OrderStatus {
    WAIT_OWNER_CONFIRM,
    WAIT_PAY,
    PAID_WAIT_PICK,
    PICKING,
    SHIPPED,
    RECEIVED,
    COMPLETED,
    CANCELLED,
    REFUNDING,
    REFUNDED;
}
