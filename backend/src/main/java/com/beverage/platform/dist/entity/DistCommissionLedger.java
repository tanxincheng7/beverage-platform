package com.beverage.platform.dist.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 佣金流水账本（biz_dist_commission_ledger：只增不删，正数 EARN 行金额不改写，冲销/打款为负数流水） */
@TableName("biz_dist_commission_ledger")
public class DistCommissionLedger {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private Long orderId;
    private String orderNo;
    private Long storeId;
    private Long buyerUserId;
    private Integer level;
    private String entryType;
    private Long ruleId;
    private String ruleType;
    private String ruleSnapshot;
    private BigDecimal baseAmount;
    private BigDecimal commissionAmount;
    private String clawbackPolicy;
    private String status;
    private LocalDateTime afterSaleExpireAt;
    private Long relatedLedgerId;
    private Long returnId;
    private Long withdrawId;
    private LocalDateTime availableTime;
    private String remark;
    private String idempotentKey;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getBuyerUserId() { return buyerUserId; }
    public void setBuyerUserId(Long buyerUserId) { this.buyerUserId = buyerUserId; }
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    public String getEntryType() { return entryType; }
    public void setEntryType(String entryType) { this.entryType = entryType; }
    public Long getRuleId() { return ruleId; }
    public void setRuleId(Long ruleId) { this.ruleId = ruleId; }
    public String getRuleType() { return ruleType; }
    public void setRuleType(String ruleType) { this.ruleType = ruleType; }
    public String getRuleSnapshot() { return ruleSnapshot; }
    public void setRuleSnapshot(String ruleSnapshot) { this.ruleSnapshot = ruleSnapshot; }
    public BigDecimal getBaseAmount() { return baseAmount; }
    public void setBaseAmount(BigDecimal baseAmount) { this.baseAmount = baseAmount; }
    public BigDecimal getCommissionAmount() { return commissionAmount; }
    public void setCommissionAmount(BigDecimal commissionAmount) { this.commissionAmount = commissionAmount; }
    public String getClawbackPolicy() { return clawbackPolicy; }
    public void setClawbackPolicy(String clawbackPolicy) { this.clawbackPolicy = clawbackPolicy; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getAfterSaleExpireAt() { return afterSaleExpireAt; }
    public void setAfterSaleExpireAt(LocalDateTime afterSaleExpireAt) { this.afterSaleExpireAt = afterSaleExpireAt; }
    public Long getRelatedLedgerId() { return relatedLedgerId; }
    public void setRelatedLedgerId(Long relatedLedgerId) { this.relatedLedgerId = relatedLedgerId; }
    public Long getReturnId() { return returnId; }
    public void setReturnId(Long returnId) { this.returnId = returnId; }
    public Long getWithdrawId() { return withdrawId; }
    public void setWithdrawId(Long withdrawId) { this.withdrawId = withdrawId; }
    public LocalDateTime getAvailableTime() { return availableTime; }
    public void setAvailableTime(LocalDateTime availableTime) { this.availableTime = availableTime; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
    public String getIdempotentKey() { return idempotentKey; }
    public void setIdempotentKey(String idempotentKey) { this.idempotentKey = idempotentKey; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
