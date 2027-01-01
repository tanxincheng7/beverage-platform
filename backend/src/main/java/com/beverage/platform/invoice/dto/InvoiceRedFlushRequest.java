package com.beverage.platform.invoice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 财务录入红字发票红冲已开票申请请求（ISSUED -> RED_FLUSHED） */
public record InvoiceRedFlushRequest(
        @NotBlank(message = "redInvoiceNo 不能为空") @Size(max = 64, message = "redInvoiceNo 不能超过 64 字符")
        String redInvoiceNo,
        @NotBlank(message = "reason 不能为空") @Size(max = 255, message = "reason 不能超过 255 字符")
        String reason) {
}
