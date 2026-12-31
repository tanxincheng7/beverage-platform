package com.beverage.platform.order.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

/** 售后退货单（biz_return_order；V7 追加 gift_refund_mode/manual_refund_voucher_no） */
@TableName("biz_return_order")
public class ReturnOrder {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String returnNo;
    private Long orderId;
    private Long storeId;
    private Long userId;
    private String returnType;
    private String status;
    private Integer isWholeOrder;
    private String reason;
    private String description;
    private String evidenceImages;
    private BigDecimal goodsRefundAmount;
    private BigDecimal freightRefundAmount;
    private BigDecimal giftDeductAmount;
    private BigDecimal actualRefundAmount;
    private BigDecimal giftDebtAmount;
    private String refundType;
    private Long refundId;
    private Long auditBy;
    private LocalDateTime auditTime;
    private String auditRemark;
    private Long receivedBy;
    private LocalDateTime receivedTime;
    private LocalDateTime completeTime;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createBy;
    private Long updateBy;
    @TableLogic
    private Integer deleted;
    private String giftRefundMode;
    private String manualRefundVoucherNo;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getReturnNo() { return returnNo; }
    public void setReturnNo(String returnNo) { this.returnNo = returnNo; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getReturnType() { return returnType; }
    public void setReturnType(String returnType) { this.returnType = returnType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getIsWholeOrder() { return isWholeOrder; }
    public void setIsWholeOrder(Integer isWholeOrder) { this.isWholeOrder = isWholeOrder; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getEvidenceImages() { return evidenceImages; }
    public void setEvidenceImages(String evidenceImages) { this.evidenceImages = evidenceImages; }
    public BigDecimal getGoodsRefundAmount() { return goodsRefundAmount; }
    public void setGoodsRefundAmount(BigDecimal goodsRefundAmount) { this.goodsRefundAmount = goodsRefundAmount; }
    public BigDecimal getFreightRefundAmount() { return freightRefundAmount; }
    public void setFreightRefundAmount(BigDecimal freightRefundAmount) { this.freightRefundAmount = freightRefundAmount; }
    public BigDecimal getGiftDeductAmount() { return giftDeductAmount; }
    public void setGiftDeductAmount(BigDecimal giftDeductAmount) { this.giftDeductAmount = giftDeductAmount; }
    public BigDecimal getActualRefundAmount() { return actualRefundAmount; }
    public void setActualRefundAmount(BigDecimal actualRefundAmount) { this.actualRefundAmount = actualRefundAmount; }
    public BigDecimal getGiftDebtAmount() { return giftDebtAmount; }
    public void setGiftDebtAmount(BigDecimal giftDebtAmount) { this.giftDebtAmount = giftDebtAmount; }
    public String getRefundType() { return refundType; }
    public void setRefundType(String refundType) { this.refundType = refundType; }
    public Long getRefundId() { return refundId; }
    public void setRefundId(Long refundId) { this.refundId = refundId; }
    public Long getAuditBy() { return auditBy; }
    public void setAuditBy(Long auditBy) { this.auditBy = auditBy; }
    public LocalDateTime getAuditTime() { return auditTime; }
    public void setAuditTime(LocalDateTime auditTime) { this.auditTime = auditTime; }
    public String getAuditRemark() { return auditRemark; }
    public void setAuditRemark(String auditRemark) { this.auditRemark = auditRemark; }
    public Long getReceivedBy() { return receivedBy; }
    public void setReceivedBy(Long receivedBy) { this.receivedBy = receivedBy; }
    public LocalDateTime getReceivedTime() { return receivedTime; }
    public void setReceivedTime(LocalDateTime receivedTime) { this.receivedTime = receivedTime; }
    public LocalDateTime getCompleteTime() { return completeTime; }
    public void setCompleteTime(LocalDateTime completeTime) { this.completeTime = completeTime; }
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
    public String getGiftRefundMode() { return giftRefundMode; }
    public void setGiftRefundMode(String giftRefundMode) { this.giftRefundMode = giftRefundMode; }
    public String getManualRefundVoucherNo() { return manualRefundVoucherNo; }
    public void setManualRefundVoucherNo(String manualRefundVoucherNo) { this.manualRefundVoucherNo = manualRefundVoucherNo; }
}
