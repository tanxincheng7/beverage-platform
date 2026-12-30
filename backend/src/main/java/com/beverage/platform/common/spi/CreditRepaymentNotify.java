package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 赊销还款支付成功通知载荷（Sprint 2 credit 模块接入 biz_type = CREDIT_REPAY 回调路由）。
 */
public record CreditRepaymentNotify(
        Long paymentId,
        String paymentNo,
        String outTradeNo,
        String transactionId,
        String channel,
        BigDecimal amount) {
}
