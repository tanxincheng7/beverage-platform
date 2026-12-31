package com.beverage.platform.dist.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 提现申请视图（银行卡号仅脱敏掩码） */
public record WithdrawVo(
        Long id,
        String withdrawNo,
        Long userId,
        BigDecimal amount,
        String bankAccountName,
        String bankName,
        String bankCardNoMask,
        String status,
        String requestNo,
        List<Long> ledgerIds,
        Long reviewBy,
        LocalDateTime reviewTime,
        String reviewRemark,
        Long paidBy,
        LocalDateTime paidTime,
        String receiptUrl,
        String payoutVoucherNo,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
