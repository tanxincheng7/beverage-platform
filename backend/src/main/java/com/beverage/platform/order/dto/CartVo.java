package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

public record CartVo(List<CartItemVo> items, BigDecimal goodsAmount, boolean wholesalePriceVisible) {
}
