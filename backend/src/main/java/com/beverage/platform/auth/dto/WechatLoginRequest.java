package com.beverage.platform.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 微信登录请求（占位接口；默认配置 wechat.auth.enabled=false 时 fail-closed，不伪造 openid/unionid）。
 */
public record WechatLoginRequest(
        @NotBlank(message = "clientType 不能为空")
        @Pattern(regexp = "MINI|APP", message = "clientType 仅支持 MINI / APP")
        String clientType,
        @NotBlank(message = "code 不能为空")
        @Size(max = 128, message = "code 长度不能超过 128")
        String code,
        @Size(max = 20, message = "bindPhone 长度不能超过 20")
        String bindPhone) {
}
