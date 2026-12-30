package com.beverage.platform.auth.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import cn.dev33.satoken.stp.StpInterface;

/**
 * Sa-Token 权限数据源：按登录用户实时查询角色与权限（sys_user_role / sys_role / sys_permission）。
 */
@Component
public class StpInterfaceImpl implements StpInterface {

    private final JdbcTemplate jdbcTemplate;

    public StpInterfaceImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT p.code
                  FROM sys_user_role ur
                  JOIN sys_role r ON r.id = ur.role_id AND r.status = 1
                  JOIN sys_role_permission rp ON rp.role_id = r.id
                  JOIN sys_permission p ON p.id = rp.permission_id AND p.status = 1
                 WHERE ur.user_id = ?
                """, String.class, Long.valueOf(loginId.toString()));
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        return jdbcTemplate.queryForList("""
                SELECT r.code
                  FROM sys_user_role ur
                  JOIN sys_role r ON r.id = ur.role_id AND r.status = 1
                 WHERE ur.user_id = ?
                """, String.class, Long.valueOf(loginId.toString()));
    }
}
