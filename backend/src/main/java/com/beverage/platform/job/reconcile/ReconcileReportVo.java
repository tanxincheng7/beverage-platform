package com.beverage.platform.job.reconcile;

import java.time.LocalDateTime;

/**
 * 每日只读资金/库存守恒巡检报告：所有计数均来自只读 SQL，不修改任何账本或业务数据。
 */
public record ReconcileReportVo(
        LocalDateTime checkedAt,
        long creditAccountConservationAnomalies,
        long creditBillConsistencyAnomalies,
        long stockConservationAnomalies,
        long commissionAccountConsistencyAnomalies,
        long manualRefundPendingCount,
        long refundingOver24hCount,
        long lateRefundRetryExhaustedCount,
        long totalAnomalies,
        boolean alertTriggered,
        boolean alertDelivered) {
}
