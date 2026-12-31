package com.beverage.platform.common.spi;

/**
 * 订单原路退款触发 SPI（由 Task 1.5 payment 模块实现）。
 * 订单侧仅在事务提交后调用（禁止事务内发 HTTP）；无实现时订单保持 REFUNDING 待退款。
 */
public interface OrderRefundTriggerSpi {

    void triggerRefund(OrderRefundRequest request);
}
