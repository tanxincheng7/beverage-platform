package com.beverage.platform.sfa.dto;

import java.math.BigDecimal;

import com.beverage.platform.customer.facade.StoreSfaBrief;

/**
 * 业务员名下门店列表视图（含 hasCoords 标识、省市与认证状态；不返回联系人手机号等敏感字段）。
 */
public record SfaStoreVo(
        Long id,
        String storeNo,
        String storeName,
        String provinceCode,
        String provinceName,
        String cityCode,
        String cityName,
        String address,
        String authStatus,
        Long salesmanId,
        boolean hasCoords,
        BigDecimal lng,
        BigDecimal lat) {

    public static SfaStoreVo from(StoreSfaBrief brief) {
        return new SfaStoreVo(brief.id(), brief.storeNo(), brief.storeName(), brief.provinceCode(),
                brief.provinceName(), brief.cityCode(), brief.cityName(), brief.address(), brief.authStatus(),
                brief.salesmanId(), brief.hasCoords(), brief.lng(), brief.lat());
    }
}
