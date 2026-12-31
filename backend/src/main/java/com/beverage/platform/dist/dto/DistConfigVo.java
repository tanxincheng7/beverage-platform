package com.beverage.platform.dist.dto;

/** 分销佣金配置视图 */
public record DistConfigVo(
        int maxCommissionLevel,
        String commissionClawbackPolicy) {
}
