package com.beverage.platform.common.util;

/**
 * 日志脱敏工具：严禁在应用日志中输出手机号明文、密码哈希、令牌等敏感信息。
 */
public final class MaskUtils {

    private MaskUtils() {
    }

    public static String maskPhone(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.length() < 7) {
            return "****";
        }
        return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    /** 银行卡号脱敏：保留前 4 后 4，中间 8 个星号；已含掩码时原样保持。 */
    public static String maskBankCard(String cardNo) {
        if (cardNo == null) {
            return null;
        }
        String digits = cardNo.trim().replaceAll("\\s", "");
        if (digits.contains("*")) {
            return digits;
        }
        if (digits.length() <= 4) {
            return "****";
        }
        if (digits.length() <= 8) {
            return digits.substring(0, 2) + "****" + digits.substring(digits.length() - 2);
        }
        return digits.substring(0, 4) + "********" + digits.substring(digits.length() - 4);
    }
}
