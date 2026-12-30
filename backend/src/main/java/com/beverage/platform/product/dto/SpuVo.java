package com.beverage.platform.product.dto;

import java.time.LocalDateTime;
import java.util.List;

public record SpuVo(
        Long id, Long categoryId, String spuCode, String name, String brand, String unit, String spec,
        String mainImage, List<String> images, String description, String status, Integer sort,
        LocalDateTime createTime, LocalDateTime updateTime) {
}
