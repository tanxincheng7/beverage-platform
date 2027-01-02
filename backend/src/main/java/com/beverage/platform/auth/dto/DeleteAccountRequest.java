package com.beverage.platform.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 账号自助注销请求：必须显式提交 confirmText = "DELETE" 作为二次确认，防止误操作。
 */
public record DeleteAccountRequest(
        @NotBlank(message = "confirmText 不能为空")
        String confirmText) {
}
