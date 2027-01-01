package com.beverage.platform.dist.dto;

import com.beverage.platform.dist.entity.DistRelation;

/** 组织关系节点视图 */
public record RelationVo(
        Long id,
        Long userId,
        Long parentId,
        String ancestorPath,
        Integer depth,
        String nodeType,
        String status) {

    public static RelationVo from(DistRelation r) {
        return new RelationVo(r.getId(), r.getUserId(), r.getParentId(), r.getAncestorPath(), r.getDepth(),
                r.getNodeType(), r.getStatus());
    }
}
