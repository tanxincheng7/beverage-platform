package com.beverage.platform.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 财务驳回请求（驳回原因必填） */
public record OfflineRejectRequest(@NotBlank @Size(max = 255) String remark) {
}
