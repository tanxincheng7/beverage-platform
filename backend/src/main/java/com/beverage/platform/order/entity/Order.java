package com.beverage.platform.order.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 订单主表（biz_order；V3 追加列见 V3__s1_order_extension.sql）。
 */
@TableName("biz_order")
public class Order {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private String orderNo;
    private String source;
    private Long storeId;
    private String storeName;
    private Long userId;
    private Long salesmanId;
    private String status;
    private String settlementType;
    private String payChannel;
    private String offlineVerifyStatus;
    private String deliveryType;
    private Long warehouseId;
    private String receiverName;
    private String receiverPhone;
    private String receiverProvinceCode;
    private String receiverProvinceName;
    private String receiverCityCode;
    private String receiverCityName;
    private String receiverDistrictCode;
    private String receiverDistrictName;
    private String receiverAddress;
    private BigDecimal receiverLng;
    private BigDecimal receiverLat;
    private Long freightTemplateId;
    private BigDecimal freightAmount;
    private BigDecimal goodsAmount;
    private BigDecimal giftRefAmount;
    private BigDecimal totalAmount;
    private BigDecimal paidAmount;
    private BigDecimal refundedAmount;
    private Long creditAccountId;
    private BigDecimal creditFrozenAmount;
    private Long ownerConfirmUserId;
    private LocalDateTime ownerConfirmTime;
    private String ownerConfirmIp;
    private String cancelType;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private LocalDateTime lockExpireTime;
    private LocalDateTime payTime;
    private LocalDateTime offlineVerifyTime;
    private Long offlineVerifyBy;
    private LocalDateTime pickTime;
    private LocalDateTime shippedTime;
    private LocalDateTime receivedTime;
    private LocalDateTime completedTime;
    private Long billId;
    private String billMonth;
    private String remark;
    private Integer version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long createBy;
    private Long updateBy;
    @TableLogic
    private Integer deleted;
    private Integer reassignSeq;
    private Long pickBy;
    private LocalDateTime autoReceiveAt;
    private LocalDateTime afterSaleExpireAt;
    private Integer printCount;
    private String logisticsNo;
    private String driverName;
    private String driverPlate;
    private String deliveryProofUrl;
    private String shareToken;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String storeName) { this.storeName = storeName; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getSalesmanId() { return salesmanId; }
    public void setSalesmanId(Long salesmanId) { this.salesmanId = salesmanId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSettlementType() { return settlementType; }
    public void setSettlementType(String settlementType) { this.settlementType = settlementType; }
    public String getPayChannel() { return payChannel; }
    public void setPayChannel(String payChannel) { this.payChannel = payChannel; }
    public String getOfflineVerifyStatus() { return offlineVerifyStatus; }
    public void setOfflineVerifyStatus(String offlineVerifyStatus) { this.offlineVerifyStatus = offlineVerifyStatus; }
    public String getDeliveryType() { return deliveryType; }
    public void setDeliveryType(String deliveryType) { this.deliveryType = deliveryType; }
    public Long getWarehouseId() { return warehouseId; }
    public void setWarehouseId(Long warehouseId) { this.warehouseId = warehouseId; }
    public String getReceiverName() { return receiverName; }
    public void setReceiverName(String receiverName) { this.receiverName = receiverName; }
    public String getReceiverPhone() { return receiverPhone; }
    public void setReceiverPhone(String receiverPhone) { this.receiverPhone = receiverPhone; }
    public String getReceiverProvinceCode() { return receiverProvinceCode; }
    public void setReceiverProvinceCode(String receiverProvinceCode) { this.receiverProvinceCode = receiverProvinceCode; }
    public String getReceiverProvinceName() { return receiverProvinceName; }
    public void setReceiverProvinceName(String receiverProvinceName) { this.receiverProvinceName = receiverProvinceName; }
    public String getReceiverCityCode() { return receiverCityCode; }
    public void setReceiverCityCode(String receiverCityCode) { this.receiverCityCode = receiverCityCode; }
    public String getReceiverCityName() { return receiverCityName; }
    public void setReceiverCityName(String receiverCityName) { this.receiverCityName = receiverCityName; }
    public String getReceiverDistrictCode() { return receiverDistrictCode; }
    public void setReceiverDistrictCode(String receiverDistrictCode) { this.receiverDistrictCode = receiverDistrictCode; }
    public String getReceiverDistrictName() { return receiverDistrictName; }
    public void setReceiverDistrictName(String receiverDistrictName) { this.receiverDistrictName = receiverDistrictName; }
    public String getReceiverAddress() { return receiverAddress; }
    public void setReceiverAddress(String receiverAddress) { this.receiverAddress = receiverAddress; }
    public BigDecimal getReceiverLng() { return receiverLng; }
    public void setReceiverLng(BigDecimal receiverLng) { this.receiverLng = receiverLng; }
    public BigDecimal getReceiverLat() { return receiverLat; }
    public void setReceiverLat(BigDecimal receiverLat) { this.receiverLat = receiverLat; }
    public Long getFreightTemplateId() { return freightTemplateId; }
    public void setFreightTemplateId(Long freightTemplateId) { this.freightTemplateId = freightTemplateId; }
    public BigDecimal getFreightAmount() { return freightAmount; }
    public void setFreightAmount(BigDecimal freightAmount) { this.freightAmount = freightAmount; }
    public BigDecimal getGoodsAmount() { return goodsAmount; }
    public void setGoodsAmount(BigDecimal goodsAmount) { this.goodsAmount = goodsAmount; }
    public BigDecimal getGiftRefAmount() { return giftRefAmount; }
    public void setGiftRefAmount(BigDecimal giftRefAmount) { this.giftRefAmount = giftRefAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public void setPaidAmount(BigDecimal paidAmount) { this.paidAmount = paidAmount; }
    public BigDecimal getRefundedAmount() { return refundedAmount; }
    public void setRefundedAmount(BigDecimal refundedAmount) { this.refundedAmount = refundedAmount; }
    public Long getCreditAccountId() { return creditAccountId; }
    public void setCreditAccountId(Long creditAccountId) { this.creditAccountId = creditAccountId; }
    public BigDecimal getCreditFrozenAmount() { return creditFrozenAmount; }
    public void setCreditFrozenAmount(BigDecimal creditFrozenAmount) { this.creditFrozenAmount = creditFrozenAmount; }
    public Long getOwnerConfirmUserId() { return ownerConfirmUserId; }
    public void setOwnerConfirmUserId(Long ownerConfirmUserId) { this.ownerConfirmUserId = ownerConfirmUserId; }
    public LocalDateTime getOwnerConfirmTime() { return ownerConfirmTime; }
    public void setOwnerConfirmTime(LocalDateTime ownerConfirmTime) { this.ownerConfirmTime = ownerConfirmTime; }
    public String getOwnerConfirmIp() { return ownerConfirmIp; }
    public void setOwnerConfirmIp(String ownerConfirmIp) { this.ownerConfirmIp = ownerConfirmIp; }
    public String getCancelType() { return cancelType; }
    public void setCancelType(String cancelType) { this.cancelType = cancelType; }
    public LocalDateTime getCancelTime() { return cancelTime; }
    public void setCancelTime(LocalDateTime cancelTime) { this.cancelTime = cancelTime; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public LocalDateTime getLockExpireTime() { return lockExpireTime; }
    public void setLockExpireTime(LocalDateTime lockExpireTime) { this.lockExpireTime = lockExpireTime; }
    public LocalDateTime getPayTime() { return payTime; }
    public void setPayTime(LocalDateTime payTime) { this.payTime = payTime; }
    public LocalDateTime getOfflineVerifyTime() { return offlineVerifyTime; }
    public void setOfflineVerifyTime(LocalDateTime offlineVerifyTime) { this.offlineVerifyTime = offlineVerifyTime; }
    public Long getOfflineVerifyBy() { return offlineVerifyBy; }
    public void setOfflineVerifyBy(Long offlineVerifyBy) { this.offlineVerifyBy = offlineVerifyBy; }
    public LocalDateTime getPickTime() { return pickTime; }
    public void setPickTime(LocalDateTime pickTime) { this.pickTime = pickTime; }
    public LocalDateTime getShippedTime() { return shippedTime; }
    public void setShippedTime(LocalDateTime shippedTime) { this.shippedTime = shippedTime; }
    public LocalDateTime getReceivedTime() { return receivedTime; }
    public void setReceivedTime(LocalDateTime receivedTime) { this.receivedTime = receivedTime; }
    public LocalDateTime getCompletedTime() { return completedTime; }
    public void setCompletedTime(LocalDateTime completedTime) { this.completedTime = completedTime; }
    public Long getBillId() { return billId; }
    public void setBillId(Long billId) { this.billId = billId; }
    public String getBillMonth() { return billMonth; }
    public void setBillMonth(String billMonth) { this.billMonth = billMonth; }
    public String getRemark() { return remark; }
    public void setRemark(String remark) { this.remark = remark; }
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
    public Integer getReassignSeq() { return reassignSeq; }
    public void setReassignSeq(Integer reassignSeq) { this.reassignSeq = reassignSeq; }
    public Long getPickBy() { return pickBy; }
    public void setPickBy(Long pickBy) { this.pickBy = pickBy; }
    public LocalDateTime getAutoReceiveAt() { return autoReceiveAt; }
    public void setAutoReceiveAt(LocalDateTime autoReceiveAt) { this.autoReceiveAt = autoReceiveAt; }
    public LocalDateTime getAfterSaleExpireAt() { return afterSaleExpireAt; }
    public void setAfterSaleExpireAt(LocalDateTime afterSaleExpireAt) { this.afterSaleExpireAt = afterSaleExpireAt; }
    public Integer getPrintCount() { return printCount; }
    public void setPrintCount(Integer printCount) { this.printCount = printCount; }
    public String getLogisticsNo() { return logisticsNo; }
    public void setLogisticsNo(String logisticsNo) { this.logisticsNo = logisticsNo; }
    public String getDriverName() { return driverName; }
    public void setDriverName(String driverName) { this.driverName = driverName; }
    public String getDriverPlate() { return driverPlate; }
    public void setDriverPlate(String driverPlate) { this.driverPlate = driverPlate; }
    public String getDeliveryProofUrl() { return deliveryProofUrl; }
    public void setDeliveryProofUrl(String deliveryProofUrl) { this.deliveryProofUrl = deliveryProofUrl; }
    public String getShareToken() { return shareToken; }
    public void setShareToken(String shareToken) { this.shareToken = shareToken; }
}
