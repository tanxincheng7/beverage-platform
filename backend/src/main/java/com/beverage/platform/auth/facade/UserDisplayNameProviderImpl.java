package com.beverage.platform.auth.facade;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.spi.UserDisplayNameProvider;

@Component
public class UserDisplayNameProviderImpl implements UserDisplayNameProvider {

    private final JdbcTemplate jdbcTemplate;

    public UserDisplayNameProviderImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String getDisplayName(Long userId) {
        if (userId == null) {
            return null;
        }
        String nickname = jdbcTemplate.query("SELECT nickname FROM sys_user WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, userId);
        return nickname == null || nickname.isBlank() ? null : nickname;
    }
}
