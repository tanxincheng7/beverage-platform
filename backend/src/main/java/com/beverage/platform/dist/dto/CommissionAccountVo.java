package com.beverage.platform.dist.dto;

import java.math.BigDecimal;

/** 个人佣金账户视图（含负余额欠款提示） */
public record CommissionAccountVo(
        Long id,
        Long userId,
        BigDecimal availableBalance,
        BigDecimal frozenWithdrawAmount,
        BigDecimal totalWithdrawn,
        Integer version,
        boolean negativeBalance,
        String debtWarning) {
}
