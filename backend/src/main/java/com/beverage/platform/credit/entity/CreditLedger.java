package com.beverage.platform.credit.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 授信流水账本（biz_credit_ledger；只增不删，UNIQUE(idempotent_key)） */
@TableName("biz_credit_ledger")
public class CreditLedger {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long accountId;
    private Long storeId;
    private Long billId;
    private Long orderId;
    private Long repaymentId;
    private String bizType;
    private BigDecimal changeAmount;
    private BigDecimal usedAmountAfter;
    private BigDecimal frozenAmountAfter;
    private BigDecimal availableAmountAfter;
    private String bizNo;
    private Long bizId;
    private Long operatorId;
    private String remark;
    private String idempotentKey;
    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getAccountId() { return accountId; }
    public void setAccountId(Long accountId) { this.accountId = accountId; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getBillId() { return billId; }
    public void setBillId(Long billId) { this.billId = billId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getRepaymentId() { return repaymentId; }
    public void setRepaymentId(Long repaymentId) { this.repaymentId = repaymentId; }
    public String getBizType() { return bizType; }
    public void setBizType(String bizType) { this.bizType = bizType; }
    public BigDecimal getChangeAmount() { return changeAmount; }
    public void setChangeAmount(BigDecimal changeAmount) { this.changeAmount = changeAmount; }
    public BigDecimal getUsedAmountAfter() { return usedAmountAfter; }
    public void setUsedAmountAfter(BigDecimal usedAmountAfter) { this.usedAmountAfter = usedAmountAfter; }
    public BigDecimal getFrozenAmountAfter() { return frozenAmountAfter; }
    public void setFrozenAmountAfter(BigDecimal frozenAmountAfter) { this.frozenAmountAfter = frozenAmountAfter; }
    public BigDecimal getAvailableAmountAfter() { return availableAmountAfter; }
    public void setAvailableAmountAfter(BigDecimal availableAmountAfter) { this.availableAmountAfter = availableAmountAfter; }
    public String getBizNo() { return bizNo; }
    public void setBizNo(String bizNo) { this.bizNo = bizNo; }
    public Long getBizId() { return bizId; }
    public void setBizId(Long bizId) { this.bizId = bizId; }
    public Long getOperatorId() { return operatorId; }
    public void setOperatorId(Long operatorId) { this.operatorId = operatorId; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getIdempotentKey() { return idempotentKey; }
    public void setIdempotentKey(String idempotentKey) { this.idempotentKey = idempotentKey; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
