package com.beverage.platform.common.enums;

/**
 * 调拨单状态（biz_stock_transfer.status）：WAIT_SHIP → IN_TRANSIT → COMPLETED；WAIT_SHIP 可 CANCELLED。
 */
public enum TransferStatus {
    WAIT_SHIP,
    IN_TRANSIT,
    COMPLETED,
    CANCELLED
}
