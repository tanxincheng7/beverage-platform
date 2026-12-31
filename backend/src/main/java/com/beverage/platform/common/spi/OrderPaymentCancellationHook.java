package com.beverage.platform.common.spi;

/**
 * 订单取消后置钩子（由 payment 模块实现）：订单取消事务提交后调用，尽力关闭渠道侧未支付的线上预支付单。
 * 严禁在事务内调用（涉及渠道 HTTP closeOrder）；迟到支付成功回调由 payment 自动原路退款兜底。
 */
public interface OrderPaymentCancellationHook {

    void onOrderCancelled(Long orderId);
}
