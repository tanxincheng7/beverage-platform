package com.beverage.platform.dist.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 创建组织关系节点请求（parentId 为父关系节点ID；null 创建根节点） */
public record RelationCreateRequest(
        @NotNull Long userId,
        Long parentId,
        @Size(max = 24) String nodeType) {
}
