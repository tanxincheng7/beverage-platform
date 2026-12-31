package com.beverage.platform.payment.dto;

import jakarta.validation.constraints.Size;

/** 财务审核通过请求（remark 可选） */
public record OfflineApproveRequest(@Size(max = 255) String remark) {
}
