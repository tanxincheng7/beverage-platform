package com.beverage.platform.auth.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 切换当前门店请求：只接受 storeId，任何角色/认证状态字段均不接受（一律以数据库为准）。
 */
public record SwitchStoreRequest(
        @NotNull(message = "storeId 不能为空") Long storeId) {
}
