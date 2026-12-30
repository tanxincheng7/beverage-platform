package com.beverage.platform.order.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 订单域错误码（ORDER / SFA 段，见 docs/03-ENUMS-AND-ERRORS.md §3.2 与 docs/api/order.md §7）。
 */
public enum OrderErrorCode implements ErrorCode {

    ORDER_NOT_FOUND("ORDER_404_001", "订单不存在", 404),
    CART_ITEM_NOT_FOUND("ORDER_404_002", "购物车项不存在", 404),
    ACCESS_DENIED("ORDER_403_001", "无权操作该订单", 403),
    SHARE_TOKEN_INVALID("ORDER_403_002", "代下单分享令牌无效", 403),
    STATUS_INVALID("ORDER_409_001", "订单状态不允许该操作", 409),
    PICKING_FORBIDDEN_CANCEL("ORDER_409_002", "订单已进入配货，禁止自助秒退，请走售后", 409),
    OFFLINE_VERIFIED_FORBIDDEN_CANCEL("ORDER_409_003", "对公转账已核销订单禁止自助秒退，请走售后退预存款或线下退回", 409),
    PAYMENT_EXPIRED("ORDER_409_004", "订单已超过支付时效或锁库已过期", 409),
    PRICE_CHANGED("ORDER_409_005", "结算时价格或库存已变动，请重新确认", 409),
    ASSISTED_ORDER_EXPIRED("ORDER_422_001", "代下单待确认订单已过期", 422),
    ORDER_TYPE_UNSUPPORTED("ORDER_422_002", "该订单类型不支持当前操作", 422),
    DELIVERY_INFO_INVALID("ORDER_422_003", "配送信息不合法（物流单号/签收凭证等）", 422),
    SFA_NOT_STORE_SALESMAN("SFA_403_001", "非该门店归属业务员，不可代下单/打卡", 403);

    private final String code;
    private final String message;
    private final int httpStatus;

    OrderErrorCode(String code, String message, int httpStatus) {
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
