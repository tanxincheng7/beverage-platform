package com.beverage.platform.common.spi;

/**
 * 赊销还款支付回调 SPI（由 Sprint 2 credit 模块实现）。
 * payment 在 biz_payment_record.biz_type = CREDIT_REPAY 的支付成功回调中路由调用；
 * 无实现时 fail-closed 抛 COMMON_400_003，严禁静默放行。
 */
public interface CreditRepaymentSpi {

    void onRepaymentSuccess(CreditRepaymentNotify notify);
}
