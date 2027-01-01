package com.beverage.platform.dist.dto;

import jakarta.validation.constraints.Size;

/** 财务审批并确认线下打款请求（receiptUrl 与 payoutVoucherNo 至少提供一项） */
public record WithdrawPayRequest(
        @Size(max = 255) String receiptUrl,
        @Size(max = 64) String payoutVoucherNo,
        @Size(max = 255) String remark) {
}
