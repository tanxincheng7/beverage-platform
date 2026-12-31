package com.beverage.platform.sfa.dto;

/** 后台拜访审批请求：status=APPROVED/REJECTED */
public record VisitAuditRequest(String status, String auditRemark) {
}
