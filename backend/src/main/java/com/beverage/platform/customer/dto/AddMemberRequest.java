package com.beverage.platform.customer.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新增 STAFF 子账号请求（按手机号绑定已注册且 ENABLED 的账号）。
 */
public record AddMemberRequest(
        @NotBlank(message = "手机号不能为空") @Size(max = 20) String phone,
        List<String> permissions) {
}
