package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 授信流水视图 */
public record CreditLedgerVo(
        Long id,
        Long accountId,
        Long storeId,
        Long billId,
        Long orderId,
        Long repaymentId,
        String bizType,
        BigDecimal changeAmount,
        BigDecimal usedAmountAfter,
        BigDecimal frozenAmountAfter,
        BigDecimal availableAmountAfter,
        String bizNo,
        Long bizId,
        Long operatorId,
        String remark,
        String idempotentKey,
        LocalDateTime createTime) {
}
