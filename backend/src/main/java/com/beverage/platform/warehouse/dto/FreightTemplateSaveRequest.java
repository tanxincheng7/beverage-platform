package com.beverage.platform.warehouse.dto;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FreightTemplateSaveRequest(
        @NotBlank(message = "模板名称不能为空") @Size(max = 128) String name,
        @NotBlank(message = "chargeType 不能为空") String chargeType,
        BigDecimal baseFee,
        BigDecimal freeThreshold,
        List<RegionRule> regionRules,
        Integer status) {
}
