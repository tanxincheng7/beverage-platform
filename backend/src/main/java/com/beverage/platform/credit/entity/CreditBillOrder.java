package com.beverage.platform.credit.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 账单-订单关联（biz_credit_bill_order；UNIQUE(order_id)，V6 追加 is_paid_off） */
@TableName("biz_credit_bill_order")
public class CreditBillOrder {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long billId;
    private Long orderId;
    private String orderNo;
    private Long storeId;
    private BigDecimal amount;
    private Integer isPaidOff;
    private LocalDateTime createTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getBillId() { return billId; }
    public void setBillId(Long billId) { this.billId = billId; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public Integer getIsPaidOff() { return isPaidOff; }
    public void setIsPaidOff(Integer isPaidOff) { this.isPaidOff = isPaidOff; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
}
