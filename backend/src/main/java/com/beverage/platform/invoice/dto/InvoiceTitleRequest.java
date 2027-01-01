package com.beverage.platform.invoice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 发票抬头新增/修改请求（长度约束对齐 biz_invoice_title DDL 列长度） */
public record InvoiceTitleRequest(
        @NotBlank @Size(max = 16) String titleType,
        @NotBlank @Size(max = 128) String titleName,
        @Size(max = 32) String taxNo,
        @Size(max = 64) String bankName,
        @Size(max = 64) String bankAccount,
        @Size(max = 255) String address,
        @Size(max = 32) String phone,
        @Size(max = 128) String email,
        @Min(0) @Max(1) Integer isDefault) {
}
