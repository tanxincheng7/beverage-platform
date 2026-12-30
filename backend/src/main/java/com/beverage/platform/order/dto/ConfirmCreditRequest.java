package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConfirmCreditRequest(
        @NotBlank(message = "shareToken 不能为空") @Size(max = 64) String shareToken) {
}
