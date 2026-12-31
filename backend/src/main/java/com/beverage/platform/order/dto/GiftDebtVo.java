package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.order.entity.ReturnGiftDebt;

/** 赠品欠款视图 */
public record GiftDebtVo(
        Long id,
        Long orderId,
        Long returnId,
        String returnNo,
        Long storeId,
        Long giftLineId,
        BigDecimal debtAmount,
        BigDecimal paidAmount,
        String status,
        String offsetRef,
        String remark,
        Long operatorId,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static GiftDebtVo from(ReturnGiftDebt d) {
        return new GiftDebtVo(d.getId(), d.getOrderId(), d.getReturnId(), d.getReturnNo(), d.getStoreId(),
                d.getGiftLineId(), d.getDebtAmount(), d.getPaidAmount(), d.getStatus(), d.getOffsetRef(),
                d.getRemark(), d.getOperatorId(), d.getCreateTime(), d.getUpdateTime());
    }
}
