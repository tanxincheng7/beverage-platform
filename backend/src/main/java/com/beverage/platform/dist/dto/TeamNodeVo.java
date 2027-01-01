package com.beverage.platform.dist.dto;

/** 个人团队节点视图 */
public record TeamNodeVo(
        Long relationId,
        Long userId,
        Integer depth,
        String status) {
}
