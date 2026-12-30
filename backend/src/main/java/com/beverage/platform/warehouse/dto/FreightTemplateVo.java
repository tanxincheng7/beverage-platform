package com.beverage.platform.warehouse.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record FreightTemplateVo(
        Long id, String name, String chargeType, BigDecimal baseFee, BigDecimal freeThreshold,
        Object regionRules, Integer status, LocalDateTime createTime, LocalDateTime updateTime) {
}
