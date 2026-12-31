package com.beverage.platform.dist.dto;

/** 迁移组织节点请求（newParentId 为 null 表示迁为根节点） */
public record RelationReparentRequest(Long newParentId) {
}
