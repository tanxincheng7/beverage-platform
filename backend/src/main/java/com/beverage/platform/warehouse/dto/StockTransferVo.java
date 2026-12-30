package com.beverage.platform.warehouse.dto;

import java.time.LocalDateTime;
import java.util.List;

public record StockTransferVo(
        Long id, String transferNo, Long fromWarehouseId, Long toWarehouseId, List<TransferItemRequest> items,
        Integer totalQty, String status, Long operatorId, LocalDateTime shippedTime, LocalDateTime receivedTime,
        String remark, LocalDateTime createTime, LocalDateTime updateTime) {
}
