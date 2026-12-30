package com.beverage.platform.customer.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 离职一键交接（门店域）请求：storeIds 为空表示交接 fromSalesmanId 名下全部门店。
 */
public record HandoverRequest(
        @NotNull(message = "fromSalesmanId 不能为空") Long fromSalesmanId,
        @NotNull(message = "toSalesmanId 不能为空") Long toSalesmanId,
        List<Long> storeIds,
        @Size(max = 255) String remark) {
}
