package com.beverage.platform.payment.gateway;

/** 渠道订单查单归一化状态 */
public enum GatewayTradeState {
    SUCCESS,
    NOTPAY,
    CLOSED,
    PROCESSING
}
