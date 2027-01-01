package com.beverage.platform.order.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 售后 / 退货域错误码（RETURN 段，见 docs/03-ENUMS-AND-ERRORS.md 与 docs/api/return.md §8）。
 */
public enum ReturnErrorCode implements ErrorCode {

    NOT_FOUND("RETURN_404_001", "售后退货单不存在", 404),
    ACCESS_DENIED("RETURN_403_001", "无权操作该退货单", 403),
    STATUS_INVALID("RETURN_409_001", "退货单状态不允许该操作", 409),
    QTY_OR_REFUND_EXCEEDED("RETURN_409_002", "退货数量超过可退数量或退款金额超过可退上限", 409),
    EVIDENCE_REQUIRED("RETURN_422_001", "破损理赔必须上传凭证照片", 422),
    GIFT_MODE_REQUIRED("RETURN_422_002", "赠品退货处理方式未选择（退回赠品 / 扣减退款）", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    ReturnErrorCode(String code, String message, int httpStatus) {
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
