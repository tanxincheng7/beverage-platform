package com.beverage.platform.common.policy;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.StoreAuthStatus;

/**
 * 门店认证防扒价公共判定策略（common 层，供 auth / customer / 后续 product 模块复用，禁止绕过）。
 * 仅当门店认证状态为 APPROVED 时后端才允许返回真实批发价；PENDING / REJECTED 一律脱敏隐藏。
 */
public final class WholesalePricePolicy {

    private WholesalePricePolicy() {
    }

    public static boolean canViewWholesalePrice(String storeAuthStatus) {
        return StoreAuthStatus.APPROVED.name().equals(storeAuthStatus);
    }

    public static boolean canViewWholesalePrice(StoreContext context) {
        return context != null && canViewWholesalePrice(context.storeAuthStatus());
    }
}
