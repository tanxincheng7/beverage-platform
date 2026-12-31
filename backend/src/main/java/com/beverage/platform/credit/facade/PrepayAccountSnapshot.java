package com.beverage.platform.credit.facade;

import java.math.BigDecimal;

/** 门店预存款账户快照（不存在账户时 balance/totalIn/totalOut 为 0.00，id 为 null） */
public record PrepayAccountSnapshot(
        Long id,
        Long storeId,
        BigDecimal balance,
        BigDecimal totalIn,
        BigDecimal totalOut,
        Integer version) {
}
