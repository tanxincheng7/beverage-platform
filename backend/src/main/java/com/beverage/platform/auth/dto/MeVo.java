package com.beverage.platform.auth.dto;

import java.util.List;

/**
 * 当前登录用户基础信息与角色列表（GET /api/v1/auth/me，供管理后台登录后拉取角色做菜单/路由过滤）。
 */
public record MeVo(Long userId, String nickname, List<String> roles) {
}
