package com.beverage.platform.warehouse.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 仓储域错误码（WAREHOUSE 段，见 docs/03-ENUMS-AND-ERRORS.md §3.2 WAREHOUSE 与 docs/api/warehouse.md §5）。
 */
public enum WarehouseErrorCode implements ErrorCode {

    WAREHOUSE_NOT_FOUND("WAREHOUSE_404_001", "仓库不存在", 404),
    STOCK_NOT_FOUND("WAREHOUSE_404_002", "库存记录不存在", 404),
    TRANSFER_NOT_FOUND("WAREHOUSE_404_003", "调拨单不存在", 404),
    FREIGHT_TEMPLATE_NOT_FOUND("WAREHOUSE_404_004", "运费模板不存在", 404),
    COVERAGE_NOT_FOUND("WAREHOUSE_404_005", "覆盖区域记录不存在", 404),
    NO_WAREHOUSE_COVERAGE("WAREHOUSE_409_001", "该仓库不覆盖门店收货区域", 409),
    STOCK_INSUFFICIENT("WAREHOUSE_409_002", "可用库存不足", 409),
    LOCK_NOT_ENOUGH("WAREHOUSE_409_003", "库存锁定已过期或已释放", 409),
    STOCK_CONCURRENT_CONFLICT("WAREHOUSE_409_004", "库存并发冲突，请重试", 409),
    TRANSFER_STATUS_INVALID("WAREHOUSE_409_005", "调拨单状态不允许该操作", 409),
    WAREHOUSE_DELETE_BLOCKED("WAREHOUSE_409_006", "仓库存在覆盖区域或库存记录，不可删除", 409),
    WAREHOUSE_OR_COVERAGE_DUPLICATED("WAREHOUSE_409_007", "仓库编号或覆盖区域已存在", 409),
    FREIGHT_TEMPLATE_DISABLED("WAREHOUSE_409_008", "运费模板已停用", 409),
    STOCK_ADJUST_INVALID("WAREHOUSE_409_009", "库存调整后不合法（physical < locked 或 available < 0）", 409),
    INVALID_PARAM("WAREHOUSE_422_001", "数量或参数不合法", 422),
    SAME_WAREHOUSE("WAREHOUSE_422_002", "调出仓与调入仓不能相同", 422),
    FREIGHT_TEMPLATE_INVALID("WAREHOUSE_422_003", "运费模板配置不合法", 422),
    WAREHOUSE_CONFIG_INVALID("WAREHOUSE_422_004", "仓库配置不合法", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    WarehouseErrorCode(String code, String message, int httpStatus) {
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
