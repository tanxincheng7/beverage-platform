package com.beverage.platform.common.exception;

/**
 * 错误码统一契约：{DOMAIN}_{HTTP}_{SEQ}，详见 docs/03-ENUMS-AND-ERRORS.md。
 */
public interface ErrorCode {

    String code();

    String message();

    int httpStatus();
}
