package com.beverage.platform.dist.dto;

/** 修改分销佣金配置请求（字段可选，至少一项） */
public record UpdateDistConfigRequest(
        Integer maxCommissionLevel,
        String commissionClawbackPolicy) {
}
