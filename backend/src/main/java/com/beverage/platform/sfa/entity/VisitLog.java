package com.beverage.platform.sfa.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 拜访打卡记录（biz_visit_log）；坐标/金额字段全部 BigDecimal，禁止 float/double */
@TableName("biz_visit_log")
public class VisitLog {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long salesmanId;
    private Long storeId;
    private LocalDateTime punchTime;
    private BigDecimal lng;
    private BigDecimal lat;
    private String coordinateSystem;
    private String coordinateSource;
    private BigDecimal storeLng;
    private BigDecimal storeLat;
    private Integer distanceM;
    private Integer thresholdM;
    private String status;
    private String abnormalRemark;
    private Long auditBy;
    private LocalDateTime auditTime;
    private String auditRemark;
    private String photoUrl;
    private String originalPhotoUrl;
    private LocalDateTime watermarkedAt;
    private Integer degradedFlag;
    private String idempotentKey;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getSalesmanId() { return salesmanId; }
    public void setSalesmanId(Long salesmanId) { this.salesmanId = salesmanId; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public LocalDateTime getPunchTime() { return punchTime; }
    public void setPunchTime(LocalDateTime punchTime) { this.punchTime = punchTime; }
    public BigDecimal getLng() { return lng; }
    public void setLng(BigDecimal lng) { this.lng = lng; }
    public BigDecimal getLat() { return lat; }
    public void setLat(BigDecimal lat) { this.lat = lat; }
    public String getCoordinateSystem() { return coordinateSystem; }
    public void setCoordinateSystem(String coordinateSystem) { this.coordinateSystem = coordinateSystem; }
    public String getCoordinateSource() { return coordinateSource; }
    public void setCoordinateSource(String coordinateSource) { this.coordinateSource = coordinateSource; }
    public BigDecimal getStoreLng() { return storeLng; }
    public void setStoreLng(BigDecimal storeLng) { this.storeLng = storeLng; }
    public BigDecimal getStoreLat() { return storeLat; }
    public void setStoreLat(BigDecimal storeLat) { this.storeLat = storeLat; }
    public Integer getDistanceM() { return distanceM; }
    public void setDistanceM(Integer distanceM) { this.distanceM = distanceM; }
    public Integer getThresholdM() { return thresholdM; }
    public void setThresholdM(Integer thresholdM) { this.thresholdM = thresholdM; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAbnormalRemark() { return abnormalRemark; }
    public void setAbnormalRemark(String abnormalRemark) { this.abnormalRemark = abnormalRemark; }
    public Long getAuditBy() { return auditBy; }
    public void setAuditBy(Long auditBy) { this.auditBy = auditBy; }
    public LocalDateTime getAuditTime() { return auditTime; }
    public void setAuditTime(LocalDateTime auditTime) { this.auditTime = auditTime; }
    public String getAuditRemark() { return auditRemark; }
    public void setAuditRemark(String auditRemark) { this.auditRemark = auditRemark; }
    public String getPhotoUrl() { return photoUrl; }
    public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
    public String getOriginalPhotoUrl() { return originalPhotoUrl; }
    public void setOriginalPhotoUrl(String originalPhotoUrl) { this.originalPhotoUrl = originalPhotoUrl; }
    public LocalDateTime getWatermarkedAt() { return watermarkedAt; }
    public void setWatermarkedAt(LocalDateTime watermarkedAt) { this.watermarkedAt = watermarkedAt; }
    public Integer getDegradedFlag() { return degradedFlag; }
    public void setDegradedFlag(Integer degradedFlag) { this.degradedFlag = degradedFlag; }
    public String getIdempotentKey() { return idempotentKey; }
    public void setIdempotentKey(String idempotentKey) { this.idempotentKey = idempotentKey; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
