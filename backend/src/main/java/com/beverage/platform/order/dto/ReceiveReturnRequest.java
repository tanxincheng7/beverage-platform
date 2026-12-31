package com.beverage.platform.order.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** 仓库确认收到退货请求：必须为每条退货明细（含退回赠品）选择 GOOD_STOCK / SCRAP_STOCK */
public record ReceiveReturnRequest(
        @NotEmpty @Size(max = 100) List<@Valid ReturnDisposeItem> items) {
}
