package com.beverage.platform.credit.support;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.constant.BusinessConstants;

/**
 * 赊销配置读取：repay_day_of_month / bill_cutoff_basis / credit_grace_days 与数据库当前日期。
 * 逾期判定/提醒阶段一律以数据库 CURDATE() 为基准，禁止用应用服务器日期替代。
 */
@Component
public class CreditConfigReader {

    private static final Logger log = LoggerFactory.getLogger(CreditConfigReader.class);
    public static final int DEFAULT_GRACE_DAYS = 3;
    public static final int DEFAULT_REPAY_DAY = 15;

    private final JdbcTemplate jdbcTemplate;

    public CreditConfigReader(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int graceDays() {
        String raw = read(BusinessConstants.ConfigKey.CREDIT_GRACE_DAYS);
        if (raw == null) {
            return DEFAULT_GRACE_DAYS;
        }
        try {
            int days = Integer.parseInt(raw.trim());
            return days >= 0 ? days : DEFAULT_GRACE_DAYS;
        } catch (NumberFormatException e) {
            log.warn("invalid credit_grace_days config, fallback to {}", DEFAULT_GRACE_DAYS);
            return DEFAULT_GRACE_DAYS;
        }
    }

    public int repayDayOfMonth() {
        String raw = read(BusinessConstants.ConfigKey.REPAY_DAY_OF_MONTH);
        if (raw == null) {
            return DEFAULT_REPAY_DAY;
        }
        try {
            int day = Integer.parseInt(raw.trim());
            return day >= 1 && day <= 31 ? day : DEFAULT_REPAY_DAY;
        } catch (NumberFormatException e) {
            log.warn("invalid repay_day_of_month config, fallback to {}", DEFAULT_REPAY_DAY);
            return DEFAULT_REPAY_DAY;
        }
    }

    /** Sprint 2.1 仅实现 SHIPPED_AT 切账；RECEIVED_AT 为预留扩展，当前降级按 shipped_at 切账并告警 */
    public String billCutoffBasis() {
        String raw = read(BusinessConstants.ConfigKey.BILL_CUTOFF_BASIS);
        if ("RECEIVED_AT".equalsIgnoreCase(raw == null ? "" : raw.trim())) {
            log.warn("bill_cutoff_basis=RECEIVED_AT is reserved; fallback to SHIPPED_AT in current sprint");
        }
        return "SHIPPED_AT";
    }

    /** 数据库当前日期 YYYY-MM-DD（通知幂等键日期段统一取数据库日期） */
    public String currentDbDate() {
        return jdbcTemplate.queryForObject("SELECT DATE_FORMAT(CURDATE(), '%Y-%m-%d')", String.class);
    }

    private String read(String key) {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key = ?", String.class, key);
        return values.isEmpty() ? null : values.get(0);
    }
}
