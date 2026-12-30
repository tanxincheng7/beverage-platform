package com.beverage.platform.product.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 买赠/满赠规则（biz_promo_gift_rule；per_tier 1=叠加 0=不叠加）。
 */
@TableName("biz_promo_gift_rule")
public class PromoGiftRule {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String name;
    private String ruleType;
    private Long mainSkuId;
    private Long giftSkuId;
    private Integer thresholdQty;
    private BigDecimal thresholdAmount;
    private Integer giftQty;
    private Integer perTier;
    private Integer maxGiftQty;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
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
    public String getRuleType() { return ruleType; }
    public void setRuleType(String ruleType) { this.ruleType = ruleType; }
    public Long getMainSkuId() { return mainSkuId; }
    public void setMainSkuId(Long mainSkuId) { this.mainSkuId = mainSkuId; }
    public Long getGiftSkuId() { return giftSkuId; }
    public void setGiftSkuId(Long giftSkuId) { this.giftSkuId = giftSkuId; }
    public Integer getThresholdQty() { return thresholdQty; }
    public void setThresholdQty(Integer thresholdQty) { this.thresholdQty = thresholdQty; }
    public BigDecimal getThresholdAmount() { return thresholdAmount; }
    public void setThresholdAmount(BigDecimal thresholdAmount) { this.thresholdAmount = thresholdAmount; }
    public Integer getGiftQty() { return giftQty; }
    public void setGiftQty(Integer giftQty) { this.giftQty = giftQty; }
    public Integer getPerTier() { return perTier; }
    public void setPerTier(Integer perTier) { this.perTier = perTier; }
    public Integer getMaxGiftQty() { return maxGiftQty; }
    public void setMaxGiftQty(Integer maxGiftQty) { this.maxGiftQty = maxGiftQty; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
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
