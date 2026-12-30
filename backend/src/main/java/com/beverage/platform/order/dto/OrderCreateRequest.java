package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.product.facade.PurchaseItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * 自助下单请求（仅接受 skuId+qty 与配送/收货信息，不接受任何前端价格字段；expectedPayableAmount 仅用于校验一致）。
 */
public record OrderCreateRequest(
        @NotEmpty(message = "items 不能为空") List<@Valid PurchaseItem> items,
        @NotBlank(message = "deliveryType 不能为空") String deliveryType,
        @NotBlank(message = "payChannel 不能为空") String payChannel,
        Long freightTemplateId,
        BigDecimal expectedPayableAmount,
        @Size(max = 64) String receiverName,
        @Size(max = 20) String receiverPhone,
        @Size(max = 255) String receiverAddress,
        @Size(max = 500) String remark) {
}
