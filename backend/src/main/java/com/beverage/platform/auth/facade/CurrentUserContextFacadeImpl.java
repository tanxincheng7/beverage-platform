package com.beverage.platform.auth.facade;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.RoleCode;

import cn.dev33.satoken.stp.StpUtil;

/**
 * {@link CurrentUserContextFacade} 实现：只读查询 sys_user / sys_user_role / sys_role。
 */
@Component
public class CurrentUserContextFacadeImpl implements CurrentUserContextFacade {

    private final JdbcTemplate jdbcTemplate;

    public CurrentUserContextFacadeImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    @Override
    public boolean currentUserHasRole(RoleCode role) {
        return hasRole(currentUserId(), role);
    }

    @Override
    public boolean hasRole(Long userId, RoleCode role) {
        if (userId == null || role == null) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                  FROM sys_user_role ur
                  JOIN sys_role r ON r.id = ur.role_id AND r.status = 1
                 WHERE ur.user_id = ? AND r.code = ?
                """, Integer.class, userId, role.name());
        return count != null && count > 0;
    }

    @Override
    public Long findEnabledUserIdByPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        List<Long> ids = jdbcTemplate.queryForList("""
                SELECT id FROM sys_user
                 WHERE phone = ? AND status = 'ENABLED' AND deleted = 0
                 LIMIT 1
                """, Long.class, phone);
        return ids.isEmpty() ? null : ids.get(0);
    }

    @Override
    public boolean isEnabledUser(Long userId) {
        if (userId == null) {
            return false;
        }
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM sys_user
                 WHERE id = ? AND status = 'ENABLED' AND deleted = 0
                """, Integer.class, userId);
        return count != null && count > 0;
    }

    @Override
    public String getSalesRegionCode(Long userId) {
        if (userId == null) {
            return null;
        }
        List<String> rows = jdbcTemplate.queryForList("""
                SELECT sales_region_code FROM sys_user
                 WHERE id = ? AND deleted = 0
                """, String.class, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public UserBrief findUserBrief(Long userId) {
        if (userId == null) {
            return null;
        }
        List<UserBrief> rows = jdbcTemplate.query("""
                SELECT id, phone, nickname FROM sys_user
                 WHERE id = ? AND deleted = 0
                 LIMIT 1
                """, (rs, i) -> new UserBrief(rs.getLong("id"), rs.getString("phone"), rs.getString("nickname")),
                userId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
