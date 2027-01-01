package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.util.Map;

/** 线上还款发起响应（含支付调起参数） */
public record OnlineRepaymentVo(
        Long repaymentId,
        String repaymentNo,
        String channel,
        BigDecimal amount,
        String status,
        Long paymentId,
        String paymentNo,
        String prepayId,
        Map<String, String> payParams) {
}
