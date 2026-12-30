package com.beverage.platform.auth.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * /api/v1/auth/smoke 响应：同时用于验证 Jackson 3 全局 BigDecimal / LocalDateTime 序列化。
 */
public record SmokeVo(
        String loginId,
        String nickname,
        LocalDateTime serverTime,
        BigDecimal sampleAmount,
        String tokenValue) {
}
