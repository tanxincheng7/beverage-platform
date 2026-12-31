package com.beverage.platform.credit.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 还款单视图 */
public record CreditRepaymentVo(
        Long id,
        String repaymentNo,
        Long accountId,
        Long storeId,
        BigDecimal amount,
        String channel,
        String status,
        String transactionId,
        List<String> receiptUrls,
        BigDecimal allocatedAmount,
        BigDecimal surplusAmount,
        String requestNo,
        Long paymentId,
        Long operatorId,
        LocalDateTime successTime,
        String remark,
        String rejectReason,
        Long verifyBy,
        LocalDateTime verifyTime,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
