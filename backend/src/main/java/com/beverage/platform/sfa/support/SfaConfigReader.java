package com.beverage.platform.sfa.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.constant.BusinessConstants;

/**
 * SFA 配置读取：访问距离阈值（visit_distance_threshold_m）与小程序定位降级模式（sfa_mp_location_mode）。
 */
@Component
public class SfaConfigReader {

    private static final Logger log = LoggerFactory.getLogger(SfaConfigReader.class);

    private final JdbcTemplate jdbcTemplate;

    public SfaConfigReader(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int thresholdMeters() {
        String raw = read(BusinessConstants.ConfigKey.VISIT_DISTANCE_THRESHOLD_M);
        if (raw == null || raw.isBlank()) {
            return SfaConstants.DEFAULT_THRESHOLD_METERS;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return value > 0 ? value : SfaConstants.DEFAULT_THRESHOLD_METERS;
        } catch (NumberFormatException e) {
            log.warn("invalid visit_distance_threshold_m config, fallback to default {}", SfaConstants.DEFAULT_THRESHOLD_METERS);
            return SfaConstants.DEFAULT_THRESHOLD_METERS;
        }
    }

    public String mpLocationMode() {
        String raw = read("sfa_mp_location_mode");
        if (raw == null || raw.isBlank()) {
            return SfaConstants.LOCATION_MODE_MANUAL_FALLBACK;
        }
        String mode = raw.trim().toUpperCase();
        if (SfaConstants.LOCATION_MODE_GPS.equals(mode) || SfaConstants.LOCATION_MODE_MANUAL_FALLBACK.equals(mode)
                || SfaConstants.LOCATION_MODE_APP_ONLY.equals(mode)) {
            return mode;
        }
        log.warn("invalid sfa_mp_location_mode config, fallback to MANUAL_FALLBACK");
        return SfaConstants.LOCATION_MODE_MANUAL_FALLBACK;
    }

    private String read(String key) {
        return jdbcTemplate.query("SELECT config_value FROM sys_config WHERE config_key = ?",
                rs -> rs.next() ? rs.getString(1) : null, key);
    }
}
