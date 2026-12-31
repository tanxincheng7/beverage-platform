package com.beverage.platform.warehouse.facade;

import java.math.BigDecimal;

import com.beverage.platform.common.enums.DeliveryType;

/**
 * 运费计算引擎 Facade（供 order 模块调用）。
 */
public interface FreightFacade {

    /** 按模板计算运费：STORE_PICKUP 固定 0.00；其余按 FIXED/FREE/BY_AMOUNT 规则计算 */
    BigDecimal calculateFreight(Long templateId, BigDecimal goodsNetAmount, DeliveryType deliveryType);

    /** 按模板 + 门店区域（支持 region_rules 省/市覆盖）计算运费 */
    BigDecimal calculateFreight(Long templateId, String provinceCode, String cityCode,
                                BigDecimal goodsNetAmount, DeliveryType deliveryType);
}
