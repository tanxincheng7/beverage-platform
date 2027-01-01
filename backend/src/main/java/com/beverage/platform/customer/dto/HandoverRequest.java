package com.beverage.platform.customer.dto;

import java.util.List;

import com.beverage.platform.common.enums.HandoverMode;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 交接请求：storeIds 为空表示交接 fromSalesmanId 名下全部门店。
 * mode 显式区分 RESIGNATION（整人离职交接）与 PARTIAL_STORE_TRANSFER（部分门店划转）；
 * 传入非空 storeIds 且未显式声明 RESIGNATION 时按 PARTIAL_STORE_TRANSFER 处理。
 */
public record HandoverRequest(
        @NotNull(message = "fromSalesmanId 不能为空") Long fromSalesmanId,
        @NotNull(message = "toSalesmanId 不能为空") Long toSalesmanId,
        List<Long> storeIds,
        HandoverMode mode,
        @Size(max = 255) String remark) {
}
