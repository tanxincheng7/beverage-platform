package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 线下对公已核销单售后结算请求：财务选择 PREPAY（退预存）或 MANUAL_REFUND（线下退回） */
public record OfflineSettleRequest(
        @NotBlank @Size(max = 20) String refundType,
        @Size(max = 64) String manualRefundVoucherNo,
        @Size(max = 255) String remark) {
}
