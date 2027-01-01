package com.beverage.platform.payment.facade;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 赊销还款支付创建结果（供 credit 模块返回小程序/App 调起支付参数）。
 */
public record CreditRepayPaymentResult(
        Long paymentId,
        String paymentNo,
        String channel,
        BigDecimal amount,
        String status,
        String prepayId,
        Map<String, String> payParams) {
}
