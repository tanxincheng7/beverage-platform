package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.product.entity.SkuLadderPrice;

/** 阶梯价后台视图（区别于门店端详情嵌套的 LadderPriceVo） */
public record LadderPriceAdminVo(
        Long id,
        Long skuId,
        Integer minQty,
        Integer maxQty,
        BigDecimal price,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static LadderPriceAdminVo from(SkuLadderPrice row) {
        return new LadderPriceAdminVo(row.getId(), row.getSkuId(), row.getMinQty(), row.getMaxQty(),
                row.getPrice() == null ? null : row.getPrice().setScale(2, java.math.RoundingMode.HALF_UP),
                row.getStatus(), row.getCreateTime(), row.getUpdateTime());
    }
}
