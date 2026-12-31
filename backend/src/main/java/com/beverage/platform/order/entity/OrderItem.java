package com.beverage.platform.order.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 订单明细快照（biz_order_item；主品 NORMAL / 赠品 GIFT 0 元行）。
 */
@TableName("biz_order_item")
public class OrderItem {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long orderId;
    private String itemType;
    private Long skuId;
    private Long spuId;
    private String skuName;
    private String spec;
    private String imageUrl;
    private Integer boxQty;
    private Integer qty;
    private BigDecimal unitPrice;
    private String priceType;
    private BigDecimal lineAmount;
    private BigDecimal giftRefPrice;
    private Long giftRuleId;
    private Long giftParentLineId;
    private Integer refundedQty;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getItemType() { return itemType; }
    public void setItemType(String itemType) { this.itemType = itemType; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public Long getSpuId() { return spuId; }
    public void setSpuId(Long spuId) { this.spuId = spuId; }
    public String getSkuName() { return skuName; }
    public void setSkuName(String skuName) { this.skuName = skuName; }
    public String getSpec() { return spec; }
    public void setSpec(String spec) { this.spec = spec; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
    public Integer getBoxQty() { return boxQty; }
    public void setBoxQty(Integer boxQty) { this.boxQty = boxQty; }
    public Integer getQty() { return qty; }
    public void setQty(Integer qty) { this.qty = qty; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    public String getPriceType() { return priceType; }
    public void setPriceType(String priceType) { this.priceType = priceType; }
    public BigDecimal getLineAmount() { return lineAmount; }
    public void setLineAmount(BigDecimal lineAmount) { this.lineAmount = lineAmount; }
    public BigDecimal getGiftRefPrice() { return giftRefPrice; }
    public void setGiftRefPrice(BigDecimal giftRefPrice) { this.giftRefPrice = giftRefPrice; }
    public Long getGiftRuleId() { return giftRuleId; }
    public void setGiftRuleId(Long giftRuleId) { this.giftRuleId = giftRuleId; }
    public Long getGiftParentLineId() { return giftParentLineId; }
    public void setGiftParentLineId(Long giftParentLineId) { this.giftParentLineId = giftParentLineId; }
    public Integer getRefundedQty() { return refundedQty; }
    public void setRefundedQty(Integer refundedQty) { this.refundedQty = refundedQty; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
