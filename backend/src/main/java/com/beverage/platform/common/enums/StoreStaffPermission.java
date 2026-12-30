package com.beverage.platform.common.enums;

/**
 * 门店子账号（STAFF）权限位（biz_store_member.permissions，逗号分隔存储）。
 */
public enum StoreStaffPermission {
    /** 查看订单 */
    ORDER_VIEW,
    /** 下单 */
    ORDER_PLACE;

    public static boolean isValid(String code) {
        if (code == null) {
            return false;
        }
        for (StoreStaffPermission value : values()) {
            if (value.name().equals(code)) {
                return true;
            }
        }
        return false;
    }
}
