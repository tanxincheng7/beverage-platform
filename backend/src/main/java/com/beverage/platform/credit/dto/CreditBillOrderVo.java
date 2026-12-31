package com.beverage.platform.credit.dto;

import java.math.BigDecimal;

/** 账单关联订单视图 */
public record CreditBillOrderVo(
        Long id,
        Long billId,
        Long orderId,
        String orderNo,
        Long storeId,
        BigDecimal amount,
        boolean paidOff) {
}
