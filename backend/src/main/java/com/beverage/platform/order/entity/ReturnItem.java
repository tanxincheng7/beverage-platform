package com.beverage.platform.order.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 售后退货明细（biz_return_item；V7 追加 refund_deduct_type） */
@TableName("biz_return_item")
public class ReturnItem {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long returnId;
    private Long orderItemId;
    private Long skuId;
    private String itemType;
    private Integer qty;
    private BigDecimal unitPrice;
    private BigDecimal refundAmount;
    private String disposeType;
    private String imageUrls;
    private LocalDateTime createTime;
    private String refundDeductType;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getReturnId() { return returnId; }
    public void setReturnId(Long returnId) { this.returnId = returnId; }
    public Long getOrderItemId() { return orderItemId; }
    public void setOrderItemId(Long orderItemId) { this.orderItemId = orderItemId; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public Integer getQty() { return qty; }
    public void setQty(Integer qty) { this.qty = qty; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    public BigDecimal getRefundAmount() { return refundAmount; }
    public void setRefundAmount(BigDecimal refundAmount) { this.refundAmount = refundAmount; }
    public String getDisposeType() { return disposeType; }
    public void setDisposeType(String disposeType) { this.disposeType = disposeType; }
    public String getImageUrls() { return imageUrls; }
    public void setImageUrls(String imageUrls) { this.imageUrls = imageUrls; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public String getRefundDeductType() { return refundDeductType; }
    public void setRefundDeductType(String refundDeductType) { this.refundDeductType = refundDeductType; }
}
