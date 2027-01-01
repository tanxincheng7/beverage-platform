package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 预存款账户视图 */
public record PrepayAccountVo(
        Long id,
        Long storeId,
        BigDecimal balance,
        BigDecimal totalIn,
        BigDecimal totalOut,
        Integer version,
        LocalDateTime updateTime) {
}
