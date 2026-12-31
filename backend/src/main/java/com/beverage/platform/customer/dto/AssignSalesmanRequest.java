package com.beverage.platform.customer.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 后台分配业务员归属请求。
 */
public record AssignSalesmanRequest(
        @NotNull(message = "salesmanId 不能为空") Long salesmanId) {
}
