package com.beverage.platform.credit.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 赊销还款记录（biz_credit_repayment；V6 追加 payment_id/reject_reason/verify_by/verify_time） */
@TableName("biz_credit_repayment")
public class CreditRepayment {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String repaymentNo;
    private Long accountId;
    private Long storeId;
    private BigDecimal amount;
    private String channel;
    private String status;
    private String transactionId;
    private String receiptUrls;
    private BigDecimal allocatedAmount;
    private BigDecimal surplusAmount;
    private String requestNo;
    private String idempotentKey;
    private Long operatorId;
    private LocalDateTime successTime;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long paymentId;
    private String rejectReason;
    private Long verifyBy;
    private LocalDateTime verifyTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRepaymentNo() { return repaymentNo; }
    public void setRepaymentNo(String repaymentNo) { this.repaymentNo = repaymentNo; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getTransactionId() { return transactionId; }
    public void setTransactionId(String transactionId) { this.transactionId = transactionId; }
    public String getReceiptUrls() { return receiptUrls; }
    public void setReceiptUrls(String receiptUrls) { this.receiptUrls = receiptUrls; }
    public BigDecimal getAllocatedAmount() { return allocatedAmount; }
    public void setAllocatedAmount(BigDecimal allocatedAmount) { this.allocatedAmount = allocatedAmount; }
    public BigDecimal getSurplusAmount() { return surplusAmount; }
    public void setSurplusAmount(BigDecimal surplusAmount) { this.surplusAmount = surplusAmount; }
    public String getRequestNo() { return requestNo; }
    public void setRequestNo(String requestNo) { this.requestNo = requestNo; }
    public String getIdempotentKey() { return idempotentKey; }
    public void setIdempotentKey(String idempotentKey) { this.idempotentKey = idempotentKey; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public LocalDateTime getSuccessTime() { return successTime; }
    public void setSuccessTime(LocalDateTime successTime) { this.successTime = successTime; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    public Long getPaymentId() { return paymentId; }
    public void setPaymentId(Long paymentId) { this.paymentId = paymentId; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public Long getVerifyBy() { return verifyBy; }
    public void setVerifyBy(Long verifyBy) { this.verifyBy = verifyBy; }
    public LocalDateTime getVerifyTime() { return verifyTime; }
    public void setVerifyTime(LocalDateTime verifyTime) { this.verifyTime = verifyTime; }
}
