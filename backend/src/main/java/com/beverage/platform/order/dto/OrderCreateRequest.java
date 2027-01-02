package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.product.facade.PurchaseItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * 自助下单请求（后端重算价格/赠品/运费，绝不接受前端金额/单价字段）。
 * settlementType 缺省 CASH；CREDIT 仅门店 OWNER 可用（payChannel 忽略并强制写 CREDIT，订单直达 PAID_WAIT_PICK 并冻结授信）。
 */
public record OrderCreateRequest(
        @NotEmpty(message = "items 不能为空") List<@Valid PurchaseItem> items,
        @NotBlank(message = "deliveryType 不能为空") String deliveryType,
        String payChannel,
        String settlementType,
        Long freightTemplateId,
        BigDecimal expectedPayableAmount,
        @Size(max = 64) String receiverName,
        @Size(max = 20) String receiverPhone,
        @Size(max = 255) String receiverAddress,
        @Size(max = 500) String remark) {
}
