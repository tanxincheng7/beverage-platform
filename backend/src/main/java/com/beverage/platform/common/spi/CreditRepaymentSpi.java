package com.beverage.platform.common.spi;

/**
 * 赊销还款支付回调 SPI（由 Sprint 2 credit 模块实现）。
 * payment 在 biz_payment_record.biz_type = CREDIT_REPAY 的支付成功回调中路由调用；
 * 无实现时 fail-closed 抛 COMMON_400_003，严禁静默放行。
 */
public interface CreditRepaymentSpi {

    /**
     * 还款支付成功回调：返回 APPLIED（本次完成核销）或 ALREADY_SETTLED（还款单此前已结清，
     * payment 必须按重复扣款自动原路退款）。
     */
    CreditRepaymentProcessResult onRepaymentSuccess(CreditRepaymentNotify notify);

    /**
     * 发起 CREDIT_REPAY 支付前，由 payment 在同一事务内调用：SELECT ... FOR UPDATE 锁定还款单并强校验
     * status == PENDING 及还款单号/门店/金额/渠道一致，防止并发生成第二笔支付单。
     */
    void lockPendingRepaymentForPayment(Long repaymentId, String repaymentNo, Long storeId,
                                        java.math.BigDecimal amount, String channel);
}
