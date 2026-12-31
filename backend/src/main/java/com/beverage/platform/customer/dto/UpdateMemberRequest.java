package com.beverage.platform.customer.dto;

import java.util.List;

/**
 * 更新 STAFF 子账号请求：status ∈ {ENABLED, DISABLED}，permissions 为权限位列表；至少提供一项。
 */
public record UpdateMemberRequest(
        String status,
        List<String> permissions) {
}
