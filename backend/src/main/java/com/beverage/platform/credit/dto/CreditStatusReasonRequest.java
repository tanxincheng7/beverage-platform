package com.beverage.platform.credit.dto;

import jakarta.validation.constraints.Size;

/** 人工冻结/解冻请求（reason 可选，仅用于审计日志） */
public record CreditStatusReasonRequest(@Size(max = 255) String reason) {
}
