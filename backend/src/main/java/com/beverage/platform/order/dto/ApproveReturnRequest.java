package com.beverage.platform.order.dto;

import jakarta.validation.constraints.Size;

/** 后台审核通过请求（remark 可选） */
public record ApproveReturnRequest(@Size(max = 255) String remark) {
}
