package com.beverage.platform.payment.facade;

/**
 * 赊销还款线上支付对外 Facade（credit 模块发起 biz_type=CREDIT_REPAY 支付；
 * 禁止 credit 直接依赖 payment 内部 service/mapper/entity）。
 */
public interface CreditRepayPaymentFacade {

    /**
     * 为还款单创建/复用线上支付单并调用渠道网关下单（短事务落 PAYING 单 → 事务外 HTTP → 短事务回写 prepay_id）。
     * 支付成功回调由 payment 既有回调链路路由 CreditRepaymentSpi。
     */
    CreditRepayPaymentResult createPayment(CreditRepayPaymentCommand command);
}
