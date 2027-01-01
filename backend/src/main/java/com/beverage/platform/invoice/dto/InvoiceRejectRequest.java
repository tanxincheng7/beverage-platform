package com.beverage.platform.invoice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 财务驳回开票申请请求 */
public record InvoiceRejectRequest(
        @NotBlank @Size(max = 255) String reason) {
}
