package com.beverage.platform.product.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SkuSaveRequest(
        @NotNull(message = "spuId 不能为空") Long spuId,
        @NotBlank(message = "skuCode 不能为空") @Size(max = 64) String skuCode,
        @NotBlank(message = "SKU 名称不能为空") @Size(max = 128) String name,
        @Size(max = 64) String flavor,
        @Size(max = 128) String spec,
        @Min(value = 1, message = "boxQty 必须大于 0") Integer boxQty,
        @NotNull(message = "basePrice 不能为空") @DecimalMin(value = "0.00", message = "basePrice 不能为负")
        @Digits(integer = 10, fraction = 2, message = "basePrice 最多两位小数") BigDecimal basePrice,
        @Min(value = 1, message = "moq 必须大于 0") Integer moq,
        @Size(max = 32) String mixGroup,
        @DecimalMin(value = "0.00") @Digits(integer = 8, fraction = 2) BigDecimal weight,
        Integer sort,
        String status,
        Integer isGiftOnly) {
}
