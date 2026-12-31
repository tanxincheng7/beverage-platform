package com.beverage.platform.customer.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 门店详情响应（含防扒价判定结果 wholesalePriceVisible）。
 */
public record StoreDetailVo(
        Long id,
        String storeNo,
        String storeName,
        Long ownerUserId,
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
        String coordinateSystem,
        String authStatus,
        String authRemark,
        LocalDateTime authTime,
        String licenseUrl,
        String storefrontUrl,
        String customerLevel,
        Long salesmanId,
        LocalDateTime bindTime,
        LocalDateTime lastOrderAt,
        String status,
        String remark,
        LocalDateTime createTime,
        LocalDateTime updateTime,
        boolean wholesalePriceVisible) {
}
