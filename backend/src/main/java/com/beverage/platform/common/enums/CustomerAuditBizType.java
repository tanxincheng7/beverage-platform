package com.beverage.platform.common.enums;

/**
 * 客户域操作审计类型（biz_customer_audit_log.biz_type）。
 */
public enum CustomerAuditBizType {
    /** 公海回收 */
    RECLAIM_PUBLIC_SEA,
    /** 门店认证审核 */
    STORE_AUDIT,
    /** 业务员认领 / 后台分配归属 */
    ASSIGN_SALESMAN,
    /** 新增子账号 */
    MEMBER_ADD,
    /** 子账号状态 / 权限位变更 */
    MEMBER_UPDATE
}
