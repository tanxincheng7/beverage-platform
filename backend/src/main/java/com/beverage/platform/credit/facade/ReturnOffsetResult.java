package com.beverage.platform.credit.facade;

import java.math.BigDecimal;

/** 赊销退货冲抵结果：offsetAmount 冲抵账单欠款，prepayAmount 转入预存款，billUnpaidAfter 冲抵后账单未还金额 */
public record ReturnOffsetResult(
        Long returnId,
        Long orderId,
        Long storeId,
        Long billId,
        BigDecimal offsetAmount,
        BigDecimal prepayAmount,
        BigDecimal billUnpaidAfter) {
}
