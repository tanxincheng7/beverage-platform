package com.beverage.platform.order.service;

import com.beverage.platform.common.spi.OrderRefundRequest;

/**
 * 取消结果：refunding=true 时需在事务提交后触发原路退款 SPI。
 */
public record OrderCancelOutcome(boolean refunding, OrderRefundRequest refundRequest) {
}
