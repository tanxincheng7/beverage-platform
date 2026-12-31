package com.beverage.platform.payment.gateway;

/** 渠道退款归一化状态 */
public enum GatewayRefundState {
    SUCCESS,
    PROCESSING,
    CLOSED,
    ABNORMAL,
    NOT_FOUND
}
