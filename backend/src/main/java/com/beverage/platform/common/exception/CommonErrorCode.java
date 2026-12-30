package com.beverage.platform.common.exception;

/**
 * 通用与系统级错误码（COMMON / SYS 段）。
 */
public enum CommonErrorCode implements ErrorCode {

    BAD_REQUEST("COMMON_400_001", "请求参数校验失败", 400),
    BODY_UNREADABLE("COMMON_400_002", "请求体格式错误", 400),
    UNSUPPORTED_OPERATION("COMMON_400_003", "暂不支持该操作", 400),
    NOT_FOUND("COMMON_404_001", "资源不存在", 404),
    METHOD_NOT_ALLOWED("COMMON_405_001", "请求方法不支持", 405),
    CONFLICT("COMMON_409_001", "数据状态已变更，请刷新重试", 409),
    RATE_LIMITED("COMMON_429_001", "请求过于频繁，请稍后再试", 429),
    INTERNAL_ERROR("SYS_500_001", "系统内部错误", 500),
    EXTERNAL_CHANNEL_ERROR("SYS_500_002", "外部支付渠道调用失败", 500),
    LOCK_TIMEOUT("SYS_500_003", "分布式锁获取超时", 500);

    private final String code;
    private final String message;
    private final int httpStatus;

    CommonErrorCode(String code, String message, int httpStatus) {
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
