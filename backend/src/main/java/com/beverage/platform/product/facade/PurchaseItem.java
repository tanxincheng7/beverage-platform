package com.beverage.platform.product.facade;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 报价 / 下单校验输入项：仅接受 skuId + qty，绝不接受前端价格字段。
 */
public record PurchaseItem(
        @NotNull(message = "skuId 不能为空") Long skuId,
        @NotNull(message = "qty 不能为空") @Min(value = 1, message = "qty 必须大于 0") Integer qty) {
}
