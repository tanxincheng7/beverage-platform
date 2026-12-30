package com.beverage.platform.product.dto;

import java.time.LocalDateTime;

import com.beverage.platform.product.entity.Category;

public record CategoryVo(
        Long id, Long parentId, String name, String icon, Integer sort, String status,
        LocalDateTime createTime, LocalDateTime updateTime) {

    public static CategoryVo from(Category c) {
        return new CategoryVo(c.getId(), c.getParentId(), c.getName(), c.getIcon(), c.getSort(), c.getStatus(),
                c.getCreateTime(), c.getUpdateTime());
    }
}
