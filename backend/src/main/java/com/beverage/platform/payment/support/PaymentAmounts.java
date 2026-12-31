package com.beverage.platform.payment.support;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.error.PaymentErrorCode;

/**
 * 金额换算工具：分与元严格精确换算（禁止浮点）。
 */
public final class PaymentAmounts {

    private PaymentAmounts() {
    }

    /** 元 → 分：multiply(100).longValueExact()，非精确整分直接拒绝 */
    public static long toCents(BigDecimal amount) {
        if (amount == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "金额不能为空");
        }
        try {
            return amount.multiply(BigDecimal.valueOf(100)).longValueExact();
        } catch (ArithmeticException e) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "金额必须精确到分");
        }
    }

    /** 分 → 元（2 位小数 HALF_UP） */
    public static BigDecimal fromCents(long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
