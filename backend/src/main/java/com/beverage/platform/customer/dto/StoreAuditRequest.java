package com.beverage.platform.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 门店认证审核请求：decision ∈ {APPROVED, REJECTED}。
 */
public record StoreAuditRequest(
        @NotBlank(message = "decision 不能为空") String decision,
        @Size(max = 255) String remark) {
}
