package com.beverage.platform.order.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 售后申请明细（仅允许原订单 NORMAL 主品行） */
public record ReturnItemRequest(
        @NotNull Long orderItemId,
        @NotNull @Min(1) Integer qty) {
}
