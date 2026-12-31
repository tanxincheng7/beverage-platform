package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 赠品欠款手动标记已收/已冲抵请求 */
public record GiftDebtSettleRequest(
        @NotBlank @Size(max = 16) String status,
        @Size(max = 64) String offsetRef,
        @Size(max = 255) String remark) {
}
