package com.beverage.platform.warehouse.dto;

import java.math.BigDecimal;

public record RegionRule(String provinceCode, String cityCode, BigDecimal fee) {
}
