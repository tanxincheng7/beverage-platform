package com.beverage.platform.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 手机号 + 密码登录请求。
 */
public record LoginRequest(
        @NotBlank(message = "手机号不能为空") String phone,
        @NotBlank(message = "密码不能为空") String password) {
}
