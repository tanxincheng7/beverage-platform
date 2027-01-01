package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.beverage.platform.order.entity.ReturnGiftDebt;
import com.beverage.platform.order.entity.ReturnItem;
import com.beverage.platform.order.entity.ReturnOrder;
import com.beverage.platform.order.support.ReturnJson;

/** 售后退货单视图 */
public record ReturnOrderVo(
        Long id,
        String returnNo,
        Long orderId,
        Long storeId,
        Long userId,
        String returnType,
        String status,
        boolean wholeOrder,
        String reason,
        String description,
        List<String> evidenceImages,
        BigDecimal goodsRefundAmount,
        BigDecimal freightRefundAmount,
        BigDecimal giftDeductAmount,
        BigDecimal actualRefundAmount,
        BigDecimal giftDebtAmount,
        String refundType,
        Long refundId,
        String giftRefundMode,
        String manualRefundVoucherNo,
        Long auditBy,
        LocalDateTime auditTime,
        String auditRemark,
        Long receivedBy,
        LocalDateTime receivedTime,
        LocalDateTime completeTime,
        LocalDateTime createTime,
        LocalDateTime updateTime,
        List<ReturnItemVo> items,
        List<GiftDebtVo> giftDebts) {

    public static ReturnOrderVo from(ReturnOrder o, List<ReturnItem> items, List<ReturnGiftDebt> debts) {
        return new ReturnOrderVo(o.getId(), o.getReturnNo(), o.getOrderId(), o.getStoreId(), o.getUserId(),
                o.getReturnType(), o.getStatus(), Integer.valueOf(1).equals(o.getIsWholeOrder()), o.getReason(),
                o.getDescription(), ReturnJson.parseList(o.getEvidenceImages()), o.getGoodsRefundAmount(),
                o.getFreightRefundAmount(), o.getGiftDeductAmount(), o.getActualRefundAmount(),
                o.getGiftDebtAmount(), o.getRefundType(), o.getRefundId(), o.getGiftRefundMode(),
                o.getManualRefundVoucherNo(), o.getAuditBy(), o.getAuditTime(), o.getAuditRemark(), o.getReceivedBy(),
                o.getReceivedTime(), o.getCompleteTime(), o.getCreateTime(), o.getUpdateTime(),
                items == null ? List.of() : items.stream().map(ReturnItemVo::from).toList(),
                debts == null ? List.of() : debts.stream().map(GiftDebtVo::from).toList());
    }
}
