package com.beverage.platform.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 后台审核驳回请求（驳回原因必填） */
public record RejectReturnRequest(
        @NotBlank @Size(max = 255) String reason) {
}
