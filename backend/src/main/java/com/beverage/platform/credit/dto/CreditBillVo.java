package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 月结账单视图 */
public record CreditBillVo(
        Long id,
        String billNo,
        Long accountId,
        Long storeId,
        String billMonth,
        LocalDate dueDate,
        BigDecimal totalAmount,
        BigDecimal paidAmount,
        BigDecimal unpaidAmount,
        String status,
        boolean overdueFlag,
        LocalDateTime settledTime,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
