package com.beverage.platform.common.spi;

/**
 * 门店区域/等级/认证状态只读视图（供区域限售与等级价计算使用，不含任何敏感字段）。
 *
 * @param storeId       门店ID
 * @param provinceCode  省编码
 * @param cityCode      市编码
 * @param customerLevel 客户等级（biz_store.customer_level）
 * @param authStatus    认证状态（PENDING/APPROVED/REJECTED）
 */
public record StoreProfileInfo(
        Long storeId,
        String provinceCode,
        String cityCode,
        String customerLevel,
        String authStatus) {
}
