package com.beverage.platform.customer.dto;

/**
 * 当前用户关联门店列表项（GET /api/v1/customer/my/stores）。
 */
public record StoreSummaryVo(
        Long storeId,
        String storeNo,
        String storeName,
        String memberRole,
        String memberStatus,
        boolean isDefault,
        String authStatus,
        String provinceCode,
        String cityCode,
        Long salesmanId) {
}
