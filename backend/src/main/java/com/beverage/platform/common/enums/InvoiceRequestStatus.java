package com.beverage.platform.common.enums;

/** 开票申请状态（biz_invoice_request.status）：SUBMITTED/PROCESSING/ISSUED/REJECTED/RED_FLUSHED */
public enum InvoiceRequestStatus {
    SUBMITTED,
    PROCESSING,
    ISSUED,
    REJECTED,
    /** 已开具蓝票后由财务录入红字发票完成红冲：终态，释放订单占用后可重新申请开票/售后 */
    RED_FLUSHED
}
