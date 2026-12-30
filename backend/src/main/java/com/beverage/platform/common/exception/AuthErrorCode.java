package com.beverage.platform.common.exception;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 认证授权错误码（AUTH 段）。
 */
public enum AuthErrorCode implements ErrorCode {

    NOT_LOGIN("AUTH_401_001", "未登录或登录已过期", 401),
    BAD_CREDENTIALS("AUTH_401_002", "账号或密码错误", 401),
    CAPTCHA_INVALID("AUTH_401_003", "验证码错误或已过期", 401),
    NO_PERMISSION("AUTH_403_001", "无权限执行该操作", 403),
    OWNER_ONLY("AUTH_403_002", "仅门店主账号（OWNER）可执行该操作", 403),
    NOT_STORE_MEMBER("AUTH_403_003", "非本门店成员，禁止访问", 403),
    ACCOUNT_DISABLED("AUTH_409_001", "账号已被禁用", 409),
    PHONE_ALREADY_REGISTERED("AUTH_409_002", "手机号已注册", 409);

    private final String code;
    private final String message;
    private final int httpStatus;

    AuthErrorCode(String code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
