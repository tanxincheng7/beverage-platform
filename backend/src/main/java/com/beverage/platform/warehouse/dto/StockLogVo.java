package com.beverage.platform.warehouse.dto;

import java.time.LocalDateTime;

import com.beverage.platform.warehouse.entity.StockLog;

public record StockLogVo(
        Long id, Long warehouseId, Long skuId, String logType, Integer changeQty, Integer beforeQty,
        Integer afterQty, String bizType, String bizNo, Long operatorId, String remark, String idempotentKey,
        LocalDateTime createTime) {

    public static StockLogVo from(StockLog l) {
        return new StockLogVo(l.getId(), l.getWarehouseId(), l.getSkuId(), l.getLogType(), l.getChangeQty(),
                l.getBeforeQty(), l.getAfterQty(), l.getBizType(), l.getBizNo(), l.getOperatorId(), l.getRemark(),
                l.getIdempotentKey(), l.getCreateTime());
    }
}
