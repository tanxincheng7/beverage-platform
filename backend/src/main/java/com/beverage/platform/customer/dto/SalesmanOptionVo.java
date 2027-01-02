package com.beverage.platform.customer.dto;

/**
 * 业务员下拉选项：仅用于归属分配/离职交接选择，手机号脱敏输出。
 */
public record SalesmanOptionVo(
        Long userId,
        String nickname,
        String salesRegionCode,
        String phoneMasked) {
}
