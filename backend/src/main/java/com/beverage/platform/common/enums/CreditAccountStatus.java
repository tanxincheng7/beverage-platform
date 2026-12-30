package com.beverage.platform.common.enums;

/**
 * 授信账户状态：逾期只置 OVERDUE_LOCKED，解封不覆盖人工 FROZEN
 */
public enum CreditAccountStatus {
    NORMAL,
    FROZEN,
    OVERDUE_LOCKED;
}
