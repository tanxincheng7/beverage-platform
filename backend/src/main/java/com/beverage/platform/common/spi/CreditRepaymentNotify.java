package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 赊销还款支付成功通知载荷（Sprint 2 credit 模块接入 biz_type = CREDIT_REPAY 回调路由）。
 *
 * @param bizId   还款单ID（biz_payment_record.order_id 存的是 repaymentId）
 * @param storeId 门店ID（biz_payment_record.store_id）
 */
public record CreditRepaymentNotify(
        Long paymentId,
        String paymentNo,
        String outTradeNo,
        String transactionId,
        String channel,
        BigDecimal amount,
        Long bizId,
        Long storeId) {
}
