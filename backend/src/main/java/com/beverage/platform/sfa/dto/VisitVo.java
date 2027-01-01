package com.beverage.platform.sfa.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.sfa.entity.VisitLog;

/** 拜访打卡记录视图（photoUrl/originalPhotoUrl 为对象存储 key） */
public record VisitVo(
        Long id,
        Long salesmanId,
        Long storeId,
        LocalDateTime punchTime,
        BigDecimal lng,
        BigDecimal lat,
        String coordinateSystem,
        String coordinateSource,
        BigDecimal storeLng,
        BigDecimal storeLat,
        Integer distanceM,
        Integer thresholdM,
        String status,
        String abnormalReason,
        Long auditBy,
        LocalDateTime auditTime,
        String auditRemark,
        String photoUrl,
        String originalPhotoUrl,
        LocalDateTime watermarkedAt,
        Integer degradedFlag,
        String idempotentKey,
        LocalDateTime createTime) {

    public static VisitVo from(VisitLog v) {
        return new VisitVo(v.getId(), v.getSalesmanId(), v.getStoreId(), v.getPunchTime(), v.getLng(), v.getLat(),
                v.getCoordinateSystem(), v.getCoordinateSource(), v.getStoreLng(), v.getStoreLat(), v.getDistanceM(),
                v.getThresholdM(), v.getStatus(), v.getAbnormalRemark(), v.getAuditBy(), v.getAuditTime(),
                v.getAuditRemark(), v.getPhotoUrl(), v.getOriginalPhotoUrl(), v.getWatermarkedAt(),
                v.getDegradedFlag(), v.getIdempotentKey(), v.getCreateTime());
    }
}
