package com.beverage.platform.order.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 门店提交售后退货 / 破损仅退款申请（金额一律由后端依据订单快照重算） */
public record CreateReturnRequest(
        @NotNull Long orderId,
        @NotBlank @Size(max = 20) String returnType,
        @Size(max = 255) String reason,
        @Size(max = 500) String description,
        @Size(max = 9) List<@NotBlank @Size(max = 255) String> evidenceImages,
        @Size(max = 24) String giftRefundMode,
        @NotEmpty @Size(max = 100) List<@Valid ReturnItemRequest> items) {
}
