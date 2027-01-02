package com.beverage.platform.customer.facade;

import java.math.BigDecimal;

/**
 * 业务员视角的门店只读摘要（客户模块向 sfa 模块暴露的 facade 视图，不泄露联系人手机号等敏感字段）。
 */
public record StoreSfaBrief(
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
        BigDecimal lng,
        BigDecimal lat) {

    public boolean hasCoords() {
        return lng != null && lat != null;
    }
}
