package com.beverage.platform.common.spi;

/** 赊销还款支付成功处理结果：应用核销 / 还款单此前已结清（本次为重复扣款，需自动退款） */
public enum CreditRepaymentProcessResult {
    APPLIED,
    ALREADY_SETTLED
}
