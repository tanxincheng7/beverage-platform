package com.beverage.platform.product.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.product.entity.ProductSku;

public record SkuAdminVo(
        Long id, Long spuId, String skuCode, String name, String flavor, String spec, Integer boxQty,
        BigDecimal basePrice, Integer moq, String mixGroup, BigDecimal weight, String status, Integer isGiftOnly,
        Integer sort, LocalDateTime createTime, LocalDateTime updateTime) {

    public static SkuAdminVo from(ProductSku s) {
        return new SkuAdminVo(s.getId(), s.getSpuId(), s.getSkuCode(), s.getName(), s.getFlavor(), s.getSpec(),
                s.getBoxQty(), s.getBasePrice(), s.getMoq(), s.getMixGroup(), s.getWeight(), s.getStatus(),
                s.getIsGiftOnly() == null ? 0 : s.getIsGiftOnly(), s.getSort(),
                s.getCreateTime(), s.getUpdateTime());
    }
}
