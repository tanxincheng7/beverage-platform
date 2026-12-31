package com.beverage.platform.credit.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 赊销域错误码（CREDIT 段，见 docs/03-ENUMS-AND-ERRORS.md 与 docs/api/credit.md §9）。
 */
public enum CreditErrorCode implements ErrorCode {

    ACCOUNT_NOT_FOUND("CREDIT_404_001", "授信账户不存在", 404),
    ACCOUNT_FROZEN("CREDIT_409_001", "授信账户已冻结，无法赊销下单", 409),
    ACCOUNT_OVERDUE_LOCKED("CREDIT_409_002", "授信账户已逾期锁定，请先结清逾期账单", 409),
    INSUFFICIENT_CREDIT("CREDIT_409_003", "可用授信额度不足", 409),
    BILL_STATUS_INVALID("CREDIT_409_004", "账单已结清或状态不允许该操作", 409),
    REPAYMENT_EXCEEDS("CREDIT_409_005", "还款金额超过待还金额", 409),
    CONCURRENT_CONFLICT("CREDIT_409_006", "并发额度变更冲突，请重试", 409),
    ALLOCATION_INVALID("CREDIT_422_001", "还款冲抵计划无效（余额不足/账单归属不符）", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    CreditErrorCode(String code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
