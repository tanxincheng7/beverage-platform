package com.beverage.platform.common.spi;

/**
 * 线上售后退款完成回调 SPI（由 order 售后模块实现）：
 * payment 在 biz_refund_record(return_id != null) 退款成功入账事务内调用，order 侧幂等完成退货单 COMPLETED
 * 并触发 OrderReturnCompletedHook；实现抛异常时随支付退款入账事务整体回滚。
 */
public interface ReturnRefundCompletedHook {

    void onReturnRefundCompleted(ReturnRefundCompletedEvent event);
}
