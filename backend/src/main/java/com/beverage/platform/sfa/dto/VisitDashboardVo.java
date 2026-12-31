package com.beverage.platform.sfa.dto;

/** 业务员拜访汇总看板 */
public record VisitDashboardVo(long storeCount, int monthVisitCount, int pendingReviewCount) {
}
