package com.beverage.platform.invoice.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 发票域错误码（docs/03-ENUMS-AND-ERRORS.md INVOICE 段）。
 */
public enum InvoiceErrorCode implements ErrorCode {

    TITLE_NOT_FOUND("INVOICE_404_001", "发票抬头不存在", 404),
    ORDER_INVOICED_OR_STATUS_INVALID("INVOICE_409_001", "订单已开票或开票申请状态不允许该操作", 409),
    TITLE_OR_AMOUNT_INVALID("INVOICE_422_001", "抬头信息与订单金额不匹配（专票校验）", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    InvoiceErrorCode(String code, String message, int httpStatus) {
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
