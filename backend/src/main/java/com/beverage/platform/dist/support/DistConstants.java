package com.beverage.platform.dist.support;

/** 分销佣金域常量（非 docs/03 独立枚举的节点状态/规则作用域集中于此，避免散落魔法字符串） */
public final class DistConstants {

    private DistConstants() {
    }

    public static final String NODE_STATUS_ACTIVE = "ACTIVE";
    public static final String NODE_STATUS_DISABLED = "DISABLED";
    public static final String NODE_TYPE_USER = "USER";
    public static final String NODE_TYPE_INTERNAL = "INTERNAL";
    public static final String NODE_TYPE_PROMOTER = "PROMOTER";
    public static final String NODE_TYPE_STORE = "STORE";
    public static final String SCOPE_GLOBAL = "GLOBAL";
    public static final String SCOPE_SKU = "SKU";
    public static final String RULE_STATUS_ENABLED = "ENABLED";
    public static final String RULE_STATUS_DISABLED = "DISABLED";
    public static final String DEBT_WARNING = "当前存在待追偿的推广奖励/业务提成欠款，后续推广奖励/业务提成将优先抵扣";
}
