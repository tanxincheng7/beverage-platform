package com.beverage.platform.common.enums;

/**
 * 月结账单状态（逾期另由 overdue_flag 标记）
 */
public enum CreditBillStatus {
    WAIT_REPAYMENT,
    PART_PAID,
    SETTLED;
}
