package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 赊销确认冻结结果（由 Sprint 2 credit 模块实现 CreditOrderSpi 返回）。
 */
public record CreditFreezeResult(Long creditAccountId, BigDecimal frozenAmount) {
}
