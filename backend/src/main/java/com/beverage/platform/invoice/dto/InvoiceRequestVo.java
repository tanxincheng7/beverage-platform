package com.beverage.platform.invoice.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.beverage.platform.invoice.entity.InvoiceRequest;

import tools.jackson.databind.JsonNode;

/** 开票申请视图 */
public record InvoiceRequestVo(
        Long id,
        String requestNo,
        Long storeId,
        Long userId,
        Long titleId,
        List<Long> orderIds,
        BigDecimal totalAmount,
        String invoiceType,
        String status,
        String invoiceNo,
        String invoicePdfUrl,
        String rejectReason,
        Long handleBy,
        LocalDateTime handleTime,
        String remark,
        LocalDateTime createTime,
        String redInvoiceNo,
        JsonNode titleSnapshot) {

    public static InvoiceRequestVo from(InvoiceRequest r, List<Long> orderIds, JsonNode titleSnapshot) {
        return new InvoiceRequestVo(r.getId(), r.getRequestNo(), r.getStoreId(), r.getUserId(), r.getTitleId(),
                orderIds, r.getTotalAmount(), r.getInvoiceType(), r.getStatus(), r.getInvoiceNo(),
                r.getInvoicePdfUrl(), r.getRejectReason(), r.getHandleBy(), r.getHandleTime(), r.getRemark(),
                r.getCreateTime(), r.getRedInvoiceNo(), titleSnapshot);
    }
}
