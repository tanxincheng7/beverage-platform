package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.product.facade.PurchaseItem;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 模式 A 业务员代下单请求：settlementType=CASH 时 payChannel 必填真实渠道；CREDIT 时服务端强制 payChannel=CREDIT。
 */
public record AssistedOrderCreateRequest(
        @NotNull(message = "storeId 不能为空") Long storeId,
        @NotEmpty(message = "items 不能为空") List<@Valid PurchaseItem> items,
        @NotBlank(message = "deliveryType 不能为空") String deliveryType,
        @NotBlank(message = "settlementType 不能为空") String settlementType,
        @Size(max = 24) String payChannel,
        Long freightTemplateId,
        BigDecimal expectedPayableAmount,
        @Size(max = 64) String receiverName,
        @Size(max = 20) String receiverPhone,
        @Size(max = 255) String receiverAddress,
        @Size(max = 500) String remark) {
}
