package com.beverage.platform.payment.dto;

import java.math.BigDecimal;
import java.util.Map;

/** 发起支付响应 */
public record PaymentCreateVo(
        Long paymentId,
        String paymentNo,
        Long orderId,
        String orderNo,
        String channel,
        BigDecimal amount,
        String status,
        String prepayId,
        Map<String, String> payParams) {
}
