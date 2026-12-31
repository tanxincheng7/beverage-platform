package com.beverage.platform.invoice.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 开票申请提交请求；totalAmount 仅为兼容客户端字段，后端完全忽略并重算。
 */
public record InvoiceRequestCreateRequest(
        Long titleId,
        List<Long> orderIds,
        String invoiceType,
        String remark,
        BigDecimal totalAmount) {
}
