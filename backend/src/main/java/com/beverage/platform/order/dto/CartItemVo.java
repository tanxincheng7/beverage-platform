package com.beverage.platform.order.dto;

import java.math.BigDecimal;

public record CartItemVo(
        Long skuId, String skuName, Integer boxQty, Integer qty,
        BigDecimal unitPrice, String priceType, BigDecimal lineAmount) {
}
