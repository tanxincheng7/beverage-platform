package com.beverage.platform.credit.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 财务线下回单驳回请求（驳回原因必填） */
public record RejectRepaymentRequest(
        @NotBlank @Size(max = 255) String reason) {
}
