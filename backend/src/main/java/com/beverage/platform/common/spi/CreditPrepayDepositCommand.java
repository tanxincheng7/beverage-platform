package com.beverage.platform.common.spi;

import java.math.BigDecimal;

import com.beverage.platform.common.enums.PrepayLedgerBizType;

/** 预存款入账命令（对公已核销单售后退预存等；由 CreditReturnOffsetSpi.depositToPrepay 委托 CreditFacade） */
public record CreditPrepayDepositCommand(
        Long storeId,
        BigDecimal amount,
        PrepayLedgerBizType bizType,
        Long bizId,
        String bizNo,
        Long operatorId,
        String remark,
        String idempotentKey) {
}
