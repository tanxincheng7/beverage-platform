package com.beverage.platform.dist.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.dist.entity.DistCommissionLedger;

/** 佣金流水视图 */
public record CommissionLedgerVo(
        Long id,
        Long userId,
        Long orderId,
        String orderNo,
        Long storeId,
        Long buyerUserId,
        Integer level,
        String entryType,
        Long ruleId,
        String ruleType,
        String ruleSnapshot,
        BigDecimal baseAmount,
        BigDecimal commissionAmount,
        String clawbackPolicy,
        String status,
        LocalDateTime afterSaleExpireAt,
        Long relatedLedgerId,
        Long returnId,
        Long withdrawId,
        LocalDateTime availableTime,
        String remark,
        String idempotentKey,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static CommissionLedgerVo from(DistCommissionLedger l) {
        return new CommissionLedgerVo(l.getId(), l.getUserId(), l.getOrderId(), l.getOrderNo(), l.getStoreId(),
                l.getBuyerUserId(), l.getLevel(), l.getEntryType(), l.getRuleId(), l.getRuleType(),
                l.getRuleSnapshot(), l.getBaseAmount(), l.getCommissionAmount(), l.getClawbackPolicy(),
                l.getStatus(), l.getAfterSaleExpireAt(), l.getRelatedLedgerId(), l.getReturnId(),
                l.getWithdrawId(), l.getAvailableTime(), l.getRemark(), l.getIdempotentKey(), l.getCreateTime(),
                l.getUpdateTime());
    }
}
