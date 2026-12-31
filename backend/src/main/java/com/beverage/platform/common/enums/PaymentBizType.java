package com.beverage.platform.common.enums;

/**
 * 支付单业务类型（biz_payment_record.biz_type，V4 新增）：决定支付成功回调的业务路由。
 */
public enum PaymentBizType {
    /** 订单支付（OrderPaymentFacade.markPaid） */
    ORDER,
    /** 赊销还款（Sprint 2 credit 模块预留，回调路由 CreditRepaymentSpi） */
    CREDIT_REPAY
}
