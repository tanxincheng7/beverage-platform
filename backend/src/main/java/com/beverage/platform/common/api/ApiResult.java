package com.beverage.platform.common.api;

import java.time.LocalDateTime;

/**
 * 全局统一响应包装。成功 code 固定为 "0"；失败 code 为 docs/03 中定义的错误码。
 */
public class ApiResult<T> {

    public static final String SUCCESS_CODE = "0";
    public static final String SUCCESS_MESSAGE = "OK";

    private String code;
    private String message;
    private T data;
    private LocalDateTime timestamp;

    public ApiResult() {
    }

    public ApiResult(String code, String message, T data, LocalDateTime timestamp) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.timestamp = timestamp;
    }

    public static <T> ApiResult<T> ok() {
        return new ApiResult<>(SUCCESS_CODE, SUCCESS_MESSAGE, null, LocalDateTime.now());
    }

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(SUCCESS_CODE, SUCCESS_MESSAGE, data, LocalDateTime.now());
    }

    public static <T> ApiResult<T> fail(String code, String message) {
        return new ApiResult<>(code, message, null, LocalDateTime.now());
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
