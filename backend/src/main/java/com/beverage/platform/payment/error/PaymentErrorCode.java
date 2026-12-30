package com.beverage.platform.payment.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 支付域错误码（PAY 段，见 docs/03-ENUMS-AND-ERRORS.md §3.2 PAY 与 docs/api/payment.md §7）。
 */
public enum PaymentErrorCode implements ErrorCode {

    RECORD_NOT_FOUND("PAY_404_001", "支付/退款记录不存在", 404),
    STATUS_INVALID("PAY_409_001", "支付单状态不允许该操作", 409),
    DUPLICATE_NOTIFY("PAY_409_002", "重复支付回调（幂等忽略）", 409),
    AMOUNT_MISMATCH("PAY_409_003", "支付金额与订单应付金额不一致", 409),
    REFUND_EXCEEDS("PAY_409_004", "退款金额超过可退金额", 409),
    OFFLINE_VOUCHER_LOCKED("PAY_409_005", "对公转账凭证已被核销或已驳回", 409),
    CHANNEL_PARAM_INVALID("PAY_422_001", "当前渠道不支持该字符/参数", 422),
    SIGNATURE_INVALID("PAY_422_002", "支付渠道签名或验签失败", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    PaymentErrorCode(String code, String message, int httpStatus) {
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
