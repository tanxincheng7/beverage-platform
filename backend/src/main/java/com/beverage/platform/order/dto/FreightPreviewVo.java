package com.beverage.platform.order.dto;

import java.math.BigDecimal;

/**
 * 门店端运费试算结果：商品金额由后端按 4 级价格重算，运费经 FreightFacade 按门店省市 + 配送方式计算
 * （STORE_PICKUP 固定 0.00；未传 freightTemplateId 时按下单口径运费 0.00）。
 */
public record FreightPreviewVo(
        BigDecimal goodsAmount,
        BigDecimal freightAmount,
        BigDecimal totalAmount,
        String deliveryType) {
}
