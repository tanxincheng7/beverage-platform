package com.beverage.platform.order.dto;

import java.math.BigDecimal;

public record DeliverySlipItemVo(
        String itemType, String skuName, String spec, Integer qty, BigDecimal unitPrice, BigDecimal lineAmount) {
}
