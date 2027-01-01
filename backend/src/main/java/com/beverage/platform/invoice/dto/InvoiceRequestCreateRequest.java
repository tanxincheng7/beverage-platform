package com.beverage.platform.invoice.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 开票申请提交请求；totalAmount 仅为兼容客户端字段，后端完全忽略并重算。
 */
public record InvoiceRequestCreateRequest(
        @NotNull Long titleId,
        @NotEmpty @Size(max = 100) List<@NotNull Long> orderIds,
        @Size(max = 16) String invoiceType,
        @Size(max = 255) String remark,
        BigDecimal totalAmount) {
}
