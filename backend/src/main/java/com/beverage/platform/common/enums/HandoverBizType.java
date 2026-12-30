package com.beverage.platform.common.enums;

/**
 * 离职交接业务域类型（biz_handover_log.biz_type）。
 */
public enum HandoverBizType {
    /** 门店归属 */
    STORE,
    /** 在途代下单 */
    ASSISTED_ORDER,
    /** 待结佣金 */
    COMMISSION,
    /** 欠单/授信跟进 */
    CREDIT_DEBT,
    /** 全量交接 */
    ALL
}
