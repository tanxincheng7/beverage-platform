package com.beverage.platform.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.support.PaymentAmounts;

import tools.jackson.databind.json.JsonMapper;

/** 支付记录视图（对公回单/财务审核响应） */
public record PaymentRecordVo(
        Long id,
        String paymentNo,
        Long orderId,
        String orderNo,
        Long storeId,
        String channel,
        String bizType,
        BigDecimal amount,
        String status,
        String transactionId,
        String outTradeNo,
        String prepayId,
        String offlineVerifyStatus,
        List<String> receiptUrls,
        String payerAccountName,
        String payerAccountNoMask,
        LocalDateTime paidOfflineTime,
        String bankRemark,
        Long verifyBy,
        LocalDateTime verifyTime,
        String verifyRemark,
        LocalDateTime notifyTime,
        LocalDateTime closeTime,
        BigDecimal refundedAmount,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static PaymentRecordVo from(PaymentRecord record, JsonMapper jsonMapper) {
        if (record == null) {
            return null;
        }
        List<String> receipts = List.of();
        if (record.getReceiptUrls() != null && !record.getReceiptUrls().isBlank()) {
            try {
                String[] parsed = jsonMapper.readValue(record.getReceiptUrls(), String[].class);
                receipts = parsed == null ? List.of() : List.of(parsed);
            } catch (RuntimeException e) {
                receipts = List.of();
            }
        }
        return new PaymentRecordVo(record.getId(), record.getPaymentNo(), record.getOrderId(), record.getOrderNo(),
                record.getStoreId(), record.getChannel(), record.getBizType(),
                PaymentAmounts.scale(record.getAmount()), record.getStatus(), record.getTransactionId(),
                record.getOutTradeNo(), record.getPrepayId(), record.getOfflineVerifyStatus(), receipts,
                record.getPayerAccountName(), record.getPayerAccountNoMask(), record.getPaidOfflineTime(),
                record.getBankRemark(), record.getVerifyBy(), record.getVerifyTime(), record.getVerifyRemark(),
                record.getNotifyTime(), record.getCloseTime(), PaymentAmounts.scale(record.getRefundedAmount()),
                record.getCreateTime(), record.getUpdateTime());
    }
}
