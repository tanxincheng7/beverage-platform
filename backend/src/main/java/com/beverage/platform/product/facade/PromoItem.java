package com.beverage.platform.product.facade;

import java.math.BigDecimal;

/**
 * 买赠计算输入：已计价的主品明细（lineAmount 为后端重算后的实付净额，不含运费）。
 */
public record PromoItem(
        Long skuId,
        String skuName,
        int qty,
        BigDecimal lineAmount) {
}
