package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 授信账户视图 */
public record CreditAccountVo(
        Long id,
        String accountNo,
        Long storeId,
        BigDecimal totalCredit,
        BigDecimal usedAmount,
        BigDecimal frozenAmount,
        BigDecimal availableAmount,
        String status,
        boolean manualFrozen,
        boolean overdueLocked,
        LocalDateTime lastOverdueCheck,
        Integer version,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
