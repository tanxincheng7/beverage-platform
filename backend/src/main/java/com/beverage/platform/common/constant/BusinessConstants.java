package com.beverage.platform.common.constant;

/**
 * 全局业务硬约束常量（与 docs/03-ENUMS-AND-ERRORS.md 保持一致）。
 */
public final class BusinessConstants {

    private BusinessConstants() {
    }

    /** 佣金派发层级硬上限：1=直推，2=间推。组织关系树不限深度，但佣金最多派发 2 级。 */
    public static final int MAX_COMMISSION_LEVEL = 2;

    /** sys_config 配置键 */
    public static final class ConfigKey {
        private ConfigKey() {
        }

        public static final String MAX_COMMISSION_LEVEL = "MAX_COMMISSION_LEVEL";
        public static final String AUTO_RECEIVE_DAYS = "auto_receive_days";
        public static final String CUSTOMER_PUBLIC_SEA_DAYS = "customer_public_sea_days";
        public static final String REPAY_DAY_OF_MONTH = "repay_day_of_month";
        public static final String BILL_CUTOFF_BASIS = "bill_cutoff_basis";
        public static final String COMMISSION_CLAWBACK_POLICY = "commission_clawback_policy";
        public static final String CREDIT_GRACE_DAYS = "credit_grace_days";
        public static final String VISIT_DISTANCE_THRESHOLD_M = "visit_distance_threshold_m";
        public static final String ASSISTED_ORDER_LOCK_HOURS = "assisted_order_lock_hours";
    }
}
