package com.beverage.platform.product.dto;

import java.math.BigDecimal;

public record LadderPriceVo(Integer minQty, Integer maxQty, BigDecimal price) {
}
