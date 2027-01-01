package com.beverage.platform.sfa.support;

/** SFA 域常量（坐标来源/拜访状态引用 common.enums；坐标提报状态与配置模式集中于此） */
public final class SfaConstants {

    private SfaConstants() {
    }

    public static final String COORDINATE_SYSTEM_GCJ02 = "gcj02";
    public static final String SUBMIT_STATUS_PENDING = "PENDING";
    public static final String SUBMIT_STATUS_APPROVED = "APPROVED";
    public static final String SUBMIT_STATUS_REJECTED = "REJECTED";
    public static final String LOCATION_MODE_GPS = "GPS";
    public static final String LOCATION_MODE_MANUAL_FALLBACK = "MANUAL_FALLBACK";
    public static final String LOCATION_MODE_APP_ONLY = "APP_ONLY";
    public static final String CLIENT_APP = "APP";
    public static final String CLIENT_MP_WEIXIN = "MP_WEIXIN";
    public static final int DEFAULT_THRESHOLD_METERS = 500;
    public static final int MAX_PHOTO_BYTES = 5 * 1024 * 1024;
    public static final String COORDINATE_PENDING_REMARK = "门店首次坐标待审核";
}
