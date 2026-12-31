package com.beverage.platform.dist.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

/** 佣金规则（biz_dist_commission_rule：GLOBAL 默认 / SKU 单 SKU 覆盖，level 仅 1/2） */
@TableName("biz_dist_commission_rule")
public class DistCommissionRule {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String name;
    private String scope;
    private Long skuId;
    private Integer level;
    private String ruleType;
    private BigDecimal amount;
    private BigDecimal rate;
    private String clawbackPolicy;
    private LocalDateTime effectiveStart;
    private LocalDateTime effectiveEnd;
    private Integer priority;
    private String status;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createBy;
    private Long updateBy;
    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public Integer getLevel() { return level; }
    public void setLevel(Integer level) { this.level = level; }
    public String getRuleType() { return ruleType; }
    public void setRuleType(String ruleType) { this.ruleType = ruleType; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public BigDecimal getRate() { return rate; }
    public void setRate(BigDecimal rate) { this.rate = rate; }
    public String getClawbackPolicy() { return clawbackPolicy; }
    public void setClawbackPolicy(String clawbackPolicy) { this.clawbackPolicy = clawbackPolicy; }
    public LocalDateTime getEffectiveStart() { return effectiveStart; }
    public void setEffectiveStart(LocalDateTime effectiveStart) { this.effectiveStart = effectiveStart; }
    public LocalDateTime getEffectiveEnd() { return effectiveEnd; }
    public void setEffectiveEnd(LocalDateTime effectiveEnd) { this.effectiveEnd = effectiveEnd; }
    public Integer getPriority() { return priority; }
    public void setPriority(Integer priority) { this.priority = priority; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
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
