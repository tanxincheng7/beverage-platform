package com.beverage.platform.credit.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

/** 门店授信账户（biz_credit_account；状态字段 status + manual_frozen + overdue_locked 三字段投影，见 docs/api/credit.md §2） */
@TableName("biz_credit_account")
public class CreditAccount {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String accountNo;
    private Long storeId;
    private BigDecimal totalCredit;
    private BigDecimal usedAmount;
    private BigDecimal frozenAmount;
    private BigDecimal availableAmount;
    private String status;
    private Integer manualFrozen;
    private Integer overdueLocked;
    private LocalDateTime lastOverdueCheck;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createBy;
    private Long updateBy;
    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getAccountNo() { return accountNo; }
    public void setAccountNo(String accountNo) { this.accountNo = accountNo; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public BigDecimal getTotalCredit() { return totalCredit; }
    public void setTotalCredit(BigDecimal totalCredit) { this.totalCredit = totalCredit; }
    public BigDecimal getUsedAmount() { return usedAmount; }
    public void setUsedAmount(BigDecimal usedAmount) { this.usedAmount = usedAmount; }
    public BigDecimal getFrozenAmount() { return frozenAmount; }
    public void setFrozenAmount(BigDecimal frozenAmount) { this.frozenAmount = frozenAmount; }
    public BigDecimal getAvailableAmount() { return availableAmount; }
    public void setAvailableAmount(BigDecimal availableAmount) { this.availableAmount = availableAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getManualFrozen() { return manualFrozen; }
    public void setManualFrozen(Integer manualFrozen) { this.manualFrozen = manualFrozen; }
    public Integer getOverdueLocked() { return overdueLocked; }
    public void setOverdueLocked(Integer overdueLocked) { this.overdueLocked = overdueLocked; }
    public LocalDateTime getLastOverdueCheck() { return lastOverdueCheck; }
    public void setLastOverdueCheck(LocalDateTime lastOverdueCheck) { this.lastOverdueCheck = lastOverdueCheck; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
    public Long getCreateBy() { return createBy; }
    public void setCreateBy(Long createBy) { this.createBy = createBy; }
    public Long getUpdateBy() { return updateBy; }
    public void setUpdateBy(Long updateBy) { this.updateBy = updateBy; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
