package com.beverage.platform.customer.facade;

import java.math.BigDecimal;

/**
 * 下单用门店快照（只读，供 order 模块记录订单快照字段）。
 */
public record StoreSnapshotInfo(
        Long storeId,
        String storeNo,
        String storeName,
        String contactName,
        String contactPhone,
        String provinceCode,
        String provinceName,
        String cityCode,
        String cityName,
        String districtCode,
        String districtName,
        String address,
        BigDecimal lng,
        BigDecimal lat,
        Long salesmanId,
        String customerLevel,
        String authStatus,
        Long ownerUserId) {
}
