package com.beverage.platform.credit.facade;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 预存款流水快照 */
public record PrepayLedgerSnapshot(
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
