package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 预存款流水视图 */
public record PrepayLedgerVo(
        Long id,
        Long accountId,
        Long storeId,
        String bizType,
        BigDecimal changeAmount,
        BigDecimal balanceAfter,
        Long bizId,
        String bizNo,
        Long operatorId,
        String remark,
        String idempotentKey,
        LocalDateTime createTime) {
}
