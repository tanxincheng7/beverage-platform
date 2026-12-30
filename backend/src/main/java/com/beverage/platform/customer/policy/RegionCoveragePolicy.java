package com.beverage.platform.customer.policy;

/**
 * 业务员区域覆盖策略：sys_user.sales_region_code 为逗号分隔省/市编码，`*` 表示全部；空表示无任何覆盖。
 * 覆盖判定：任一分段（trim 后）等于 `*`、或等于门店 provinceCode、或等于门店 cityCode。
 */
public final class RegionCoveragePolicy {

    private RegionCoveragePolicy() {
    }

    public static boolean covers(String regionCode, String provinceCode, String cityCode) {
        if (regionCode == null || regionCode.isBlank()) {
            return false;
        }
        for (String token : regionCode.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if ("*".equals(trimmed)) {
                return true;
            }
            if (!provinceCode.isBlank() && trimmed.equals(provinceCode)) {
                return true;
            }
            if (!cityCode.isBlank() && trimmed.equals(cityCode)) {
                return true;
            }
        }
        return false;
    }
}
