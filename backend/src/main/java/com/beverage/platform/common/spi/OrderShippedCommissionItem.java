package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 出库订单明细快照（佣金计提仅使用 itemType=NORMAL 主品行，GIFT 赠品行不计箱数/金额）。
 */
public record OrderShippedCommissionItem(
        String itemType,
        Long skuId,
        String skuName,
        Integer qty,
        BigDecimal unitPrice,
        BigDecimal lineAmount) {
}
