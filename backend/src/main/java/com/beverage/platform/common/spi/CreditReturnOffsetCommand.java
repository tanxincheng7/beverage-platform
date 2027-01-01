package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/** 赊销退货冲抵账单命令（order 售后模块通过 CreditReturnOffsetSpi 调用，credits 委托 CreditFacade） */
public record CreditReturnOffsetCommand(
        Long returnId,
        Long orderId,
        Long storeId,
        BigDecimal amount,
        Long operatorId,
        String remark) {
}
