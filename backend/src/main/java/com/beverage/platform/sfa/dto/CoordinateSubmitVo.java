package com.beverage.platform.sfa.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.beverage.platform.sfa.entity.StoreCoordinateSubmit;

/** 门店首次坐标提报视图 */
public record CoordinateSubmitVo(
        Long id,
        Long storeId,
        Long salesmanId,
        BigDecimal lng,
        BigDecimal lat,
        String coordinateSystem,
        String status,
        Long auditBy,
        LocalDateTime auditTime,
        String auditRemark,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static CoordinateSubmitVo from(StoreCoordinateSubmit s) {
        return new CoordinateSubmitVo(s.getId(), s.getStoreId(), s.getSalesmanId(), s.getLng(), s.getLat(),
                s.getCoordinateSystem(), s.getStatus(), s.getAuditBy(), s.getAuditTime(), s.getAuditRemark(),
                s.getCreateTime(), s.getUpdateTime());
    }
}
