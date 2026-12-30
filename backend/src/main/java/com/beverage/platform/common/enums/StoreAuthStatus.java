package com.beverage.platform.common.enums;

/**
 * 门店认证状态（未 APPROVED 时接口层隐藏批发价）
 */
public enum StoreAuthStatus {
    PENDING,
    APPROVED,
    REJECTED;
}
