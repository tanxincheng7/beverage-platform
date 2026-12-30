package com.beverage.platform.payment.support;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 渠道时间字符串解析：兼容 ISO-8601（含时区偏移）与 yyyy-MM-dd HH:mm:ss，解析失败返回 null。
 */
public final class PaymentTimes {

    private static final DateTimeFormatter SPACE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private PaymentTimes() {
    }

    public static LocalDateTime parseOrNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        try {
            return OffsetDateTime.parse(trimmed).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            // fall through
        }
        try {
            return LocalDateTime.parse(trimmed, SPACE_FORMAT);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
