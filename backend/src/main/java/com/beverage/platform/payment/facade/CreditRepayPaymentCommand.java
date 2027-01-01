package com.beverage.platform.payment.facade;

import java.math.BigDecimal;

/**
 * 赊销还款支付创建命令（金额与还款单号由 credit 模块从还款单后端读取后传入，不来自前端）。
 */
public record CreditRepayPaymentCommand(
        Long repaymentId,
        String repaymentNo,
        Long storeId,
        BigDecimal amount,
        String channel,
        String openid) {
}
