package com.beverage.platform.customer.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 客户/门店域错误码（STORE 段，见 docs/03-ENUMS-AND-ERRORS.md §3.2 STORE）。
 */
public enum StoreErrorCode implements ErrorCode {

    ACCESS_DENIED("STORE_403_001", "门店归属校验失败", 403),
    STORE_NOT_FOUND("STORE_404_001", "门店不存在", 404),
    TARGET_USER_NOT_FOUND("STORE_404_002", "目标用户不存在或已禁用", 404),
    MEMBER_NOT_FOUND("STORE_404_003", "门店成员不存在", 404),
    CROSS_REGION_BINDING_FORBIDDEN("STORE_409_002", "跨区域绑定被禁止", 409),
    AUDIT_STATUS_INVALID("STORE_409_003", "门店认证状态不允许该操作", 409),
    STORE_ALREADY_OWNED("STORE_409_004", "该门店已有归属业务员，不可认领/分配", 409),
    MEMBER_ALREADY_EXISTS("STORE_409_005", "该用户已是本店成员", 409),
    OWNER_MEMBER_IMMUTABLE("STORE_409_006", "门店主账号（OWNER）成员不允许被禁用或修改权限", 409),
    HANDOVER_VALIDATION_FAILED("STORE_422_001", "交接数据校验失败（存在在途订单/待结账单）", 422),
    INVALID_COORDINATE("STORE_422_002", "坐标必须为 gcj02 且经纬度需在合法范围内", 422),
    INVALID_PERMISSION("STORE_422_003", "STAFF 权限位不合法", 422),
    INVALID_MEMBER_STATUS("STORE_422_004", "成员状态值不合法（仅 ENABLED/DISABLED）", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    StoreErrorCode(String code, String message, int httpStatus) {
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
