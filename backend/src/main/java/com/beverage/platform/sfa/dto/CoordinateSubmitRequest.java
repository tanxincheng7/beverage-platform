package com.beverage.platform.sfa.dto;

import java.math.BigDecimal;

/** 门店首次坐标提报请求（gcj02） */
public record CoordinateSubmitRequest(BigDecimal lng, BigDecimal lat) {
}
