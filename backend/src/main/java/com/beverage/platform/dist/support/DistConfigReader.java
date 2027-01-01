package com.beverage.platform.dist.support;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.constant.BusinessConstants;
import com.beverage.platform.common.enums.CommissionClawbackPolicy;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.dist.error.DistErrorCode;

/**
 * 分销佣金配置读取：MAX_COMMISSION_LEVEL 硬上限校验（>2 立即 422 DIST_422_001）与扣回策略快照。
 */
@Component
public class DistConfigReader {

    private static final Logger log = LoggerFactory.getLogger(DistConfigReader.class);
    public static final int HARD_MAX_COMMISSION_LEVEL = BusinessConstants.MAX_COMMISSION_LEVEL;

    private final JdbcTemplate jdbcTemplate;

    public DistConfigReader(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 读取并校验 MAX_COMMISSION_LEVEL：仅允许 1 或 2；配置 >2（或非法）抛 DIST_422_001 */
    public int maxCommissionLevel() {
        String raw = read(BusinessConstants.ConfigKey.MAX_COMMISSION_LEVEL);
        if (raw == null || raw.isBlank()) {
            return HARD_MAX_COMMISSION_LEVEL;
        }
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new BizException(DistErrorCode.LEVEL_EXCEEDS_HARD_CAP);
        }
        if (value < 1 || value > HARD_MAX_COMMISSION_LEVEL) {
            throw new BizException(DistErrorCode.LEVEL_EXCEEDS_HARD_CAP);
        }
        return value;
    }

    public CommissionClawbackPolicy clawbackPolicy() {
        String raw = read(BusinessConstants.ConfigKey.COMMISSION_CLAWBACK_POLICY);
        if (raw == null || raw.isBlank()) {
            return CommissionClawbackPolicy.PROPORTIONAL;
        }
        try {
            return CommissionClawbackPolicy.valueOf(raw.trim());
        } catch (RuntimeException e) {
            log.warn("invalid commission_clawback_policy config, fallback to PROPORTIONAL");
            return CommissionClawbackPolicy.PROPORTIONAL;
        }
    }

    public String rawValue(String key) {
        return read(key);
    }

    public void update(String key, String value) {
        int updated = jdbcTemplate.update(
                "UPDATE sys_config SET config_value = ?, update_time = NOW() WHERE config_key = ?", value, key);
        if (updated == 0) {
            jdbcTemplate.update("""
                    INSERT INTO sys_config (id, config_key, config_value, description, editable, create_time, update_time)
                    VALUES (?, ?, ?, 'dist config', 1, NOW(), NOW())
                    """, com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), key, value);
        }
    }

    private String read(String key) {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key = ?", String.class, key);
        return values.isEmpty() ? null : values.get(0);
    }
}
