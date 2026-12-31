package com.beverage.platform.common.spi;

/**
 * 订单原路退款触发 SPI（由 Task 1.5 payment 模块实现）。
 * 订单侧仅在事务提交后调用（禁止事务内发 HTTP）；无实现时订单/退货单保持待退款状态。
 */
public interface OrderRefundTriggerSpi {

    void triggerRefund(OrderRefundRequest request);

    /**
     * 确定性解析订单线上已成功支付的主支付单ID（售后退款发起前由 order 显式获取并传入 OrderRefundRequest.paymentId）。
     * 无实现返回 null；存在多笔候选且无法唯一确定时由实现抛错，禁止盲选。
     */
    default Long resolvePaidPaymentId(Long orderId, String payChannel) {
        return null;
    }
}
