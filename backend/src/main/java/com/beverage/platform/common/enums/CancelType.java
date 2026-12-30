package com.beverage.platform.common.enums;

/**
 * 订单取消类型
 */
public enum CancelType {
    SELF_INSTANT_REFUND,
    USER_CANCEL,
    TIMEOUT_CANCEL,
    ADMIN_CANCEL,
    AFTER_SALE_REFUND;
}
