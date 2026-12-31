package com.beverage.platform.credit.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

/** 财务指定冲抵单笔账单计划项（amount<=0 由服务层统一按 422 CREDIT_422_001 拒绝） */
public record RepaymentAllocationItem(
        @NotNull Long billId,
        @NotNull @Digits(integer = 10, fraction = 2) BigDecimal amount) {
}
