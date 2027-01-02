package com.beverage.platform.order.dto;

import java.util.List;

import com.beverage.platform.product.facade.PurchaseItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/**
 * 门店端运费试算请求：只接受 skuId+qty 与配送方式，金额由后端重算；freightTemplateId 可选。
 */
public record FreightPreviewRequest(
        @NotEmpty(message = "items 不能为空") List<@Valid PurchaseItem> items,
        @NotBlank(message = "deliveryType 不能为空") String deliveryType,
        Long freightTemplateId) {
}
