package com.beverage.platform.credit.facade;

import java.math.BigDecimal;

/** 赊销退货冲抵命令（由退货审核模块在退货完成事务内调用；金额为本次应退主品金额） */
public record ReturnOffsetCommand(
        Long returnId,
        Long orderId,
        Long storeId,
        BigDecimal amount,
        Long operatorId,
        String remark) {
}
