package com.beverage.platform.credit.facade;

import java.math.BigDecimal;

import com.beverage.platform.common.enums.PrepayLedgerBizType;

/** 预存款入账命令（供还款溢缴款/退货转预存/对公核销售后退预存等调用；仅正向入账） */
public record PrepayDepositCommand(
        Long storeId,
        BigDecimal amount,
        PrepayLedgerBizType bizType,
        Long bizId,
        String bizNo,
        Long operatorId,
        String remark,
        String idempotentKey) {
}
