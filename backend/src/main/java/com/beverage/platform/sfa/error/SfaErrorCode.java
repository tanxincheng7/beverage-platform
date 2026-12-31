package com.beverage.platform.sfa.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * SFA 拜访域错误码（docs/03-ENUMS-AND-ERRORS.md SFA 段）。
 */
public enum SfaErrorCode implements ErrorCode {

    NOT_FOUND("SFA_404_001", "拜访记录不存在", 404),
    DISTANCE_EXCEEDED("SFA_409_001", "打卡超出允许距离阈值", 409),
    COORDINATE_MISSING("SFA_422_001", "缺少定位权限或坐标（gcj02）", 422),
    PHOTO_MISSING("SFA_422_002", "未上传现场拍照凭证", 422),
    NOT_STORE_SALESMAN("SFA_403_001", "非该门店归属业务员，不可代下单/打卡", 403);

    private final String code;
    private final String message;
    private final int httpStatus;

    SfaErrorCode(String code, String message, int httpStatus) {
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
