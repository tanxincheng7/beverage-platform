package com.beverage.platform.payment.gateway;

import java.util.Map;

/** 网关下单结果：prepayId（支付宝为空）+ 前端调起支付参数 */
public record PayCreateResult(String prepayId, Map<String, String> payParams) {
}
