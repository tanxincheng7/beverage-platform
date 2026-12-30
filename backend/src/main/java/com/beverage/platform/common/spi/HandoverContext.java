package com.beverage.platform.common.spi;

import java.util.List;

/**
 * 离职交接扩展上下文（门店域在单事务内已迁移门店后，按序传递给各业务域钩子）。
 *
 * @param handoverLogId 交接审计日志ID（biz_handover_log.id）
 * @param fromUserId    离职业务员
 * @param toUserId      接收业务员
 * @param operatorId    操作管理员
 * @param storeIds      本次已迁移门店ID清单
 * @param regionBypass  是否豁免跨区域校验（离职交接为 true，须在审计快照留痕）
 */
public record HandoverContext(
        Long handoverLogId,
        Long fromUserId,
        Long toUserId,
        Long operatorId,
        List<Long> storeIds,
        boolean regionBypass) {
}
