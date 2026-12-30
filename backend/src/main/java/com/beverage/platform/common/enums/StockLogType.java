package com.beverage.platform.common.enums;

/**
 * 库存流水类型
 */
public enum StockLogType {
    PURCHASE_IN,
    ORDER_LOCK,
    ORDER_RELEASE,
    ORDER_OUT,
    RETURN_GOOD_IN,
    RETURN_SCRAP_IN,
    TRANSFER_OUT,
    TRANSFER_IN,
    ADJUST;
}
