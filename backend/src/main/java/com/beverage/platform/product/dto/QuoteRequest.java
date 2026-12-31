package com.beverage.platform.product.dto;

import java.util.List;

import com.beverage.platform.product.facade.PurchaseItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

/**
 * 报价预览请求：仅接受 skuId + qty，绝不接受前端价格字段。
 */
public record QuoteRequest(
        @NotEmpty(message = "items 不能为空") List<@Valid PurchaseItem> items) {
}
