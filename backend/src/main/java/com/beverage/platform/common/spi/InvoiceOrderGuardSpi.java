package com.beverage.platform.common.spi;

/**
 * 订单开票状态只读 SPI（由 invoice 模块实现）：供 order 模块退货提交/审核前校验订单是否存在有效开票申请，
 * 避免退款导致开票金额不足。
 */
public interface InvoiceOrderGuardSpi {

    /** 订单是否存在于 SUBMITTED/PROCESSING/ISSUED 的有效开票申请中 */
    boolean hasActiveInvoiceRequest(Long orderId);
}
