package com.beverage.platform.dist.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 分销佣金域错误码（DIST 段，见 docs/03-ENUMS-AND-ERRORS.md 与 docs/api/dist.md §10）。
 */
public enum DistErrorCode implements ErrorCode {

    RELATION_NOT_FOUND("DIST_404_001", "分销关系不存在", 404),
    TREE_CYCLE("DIST_409_001", "不能将节点挂到自身或自身的子树下", 409),
    TREE_LOCK_TIMEOUT("DIST_409_002", "组织树变更锁获取超时，请重试", 409),
    WITHDRAW_STATUS_INVALID("DIST_409_003", "提现申请状态不允许该操作", 409),
    BALANCE_INSUFFICIENT("DIST_409_004", "可提现佣金余额不足", 409),
    CLAWBACK_PENDING("DIST_409_005", "存在待处理退货冲销，暂不可打款", 409),
    LEVEL_EXCEEDS_HARD_CAP("DIST_422_001", "佣金层级超过硬上限 MAX_COMMISSION_LEVEL=2", 422),
    SELF_PURCHASE_FORBIDDEN("DIST_422_002", "禁用自购返佣（下单人不得为佣金受益人本人）", 422),
    RELATION_PATH_TOO_LONG("DIST_422_003", "组织树路径长度超过上限 2048", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    DistErrorCode(String code, String message, int httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String message() {
        return message;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
