package com.beverage.platform.dist.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 财务驳回提现申请请求 */
public record WithdrawRejectRequest(
        @NotBlank @Size(max = 255) String reason) {
}
