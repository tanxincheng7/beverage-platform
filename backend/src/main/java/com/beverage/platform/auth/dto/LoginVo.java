package com.beverage.platform.auth.dto;

/**
 * 登录成功响应：仅返回 token 元信息与基础用户信息，不包含敏感字段。
 */
public record LoginVo(String tokenName, String tokenValue, Long userId, String nickname) {
}
