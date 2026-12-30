package com.beverage.platform.product.error;

import com.beverage.platform.common.exception.ErrorCode;

/**
 * 商品域错误码（PRODUCT 段，见 docs/03-ENUMS-AND-ERRORS.md §3.2 PRODUCT 与 docs/api/product.md §8）。
 */
public enum ProductErrorCode implements ErrorCode {

    /** 复用 docs/03 STORE 段跨域错误码：未认证门店调用报价/结算接口 */
    WHOLESALE_PRICE_HIDDEN("STORE_400_001", "门店认证未通过，价格暂不展示", 400),
    ACCESS_DENIED("PRODUCT_403_001", "无权操作该门店资源（归属校验失败）", 403),
    SKU_NOT_FOUND("PRODUCT_404_001", "商品或 SKU 不存在", 404),
    CATEGORY_NOT_FOUND("PRODUCT_404_002", "商品分类不存在", 404),
    PROMO_RULE_NOT_FOUND("PRODUCT_404_003", "赠品规则不存在", 404),
    FAVORITE_NOT_FOUND("PRODUCT_404_004", "常购记录不存在", 404),
    SKU_OFF_SHELF("PRODUCT_409_001", "商品已下架", 409),
    CODE_DUPLICATED("PRODUCT_409_002", "编码已存在", 409),
    DELETE_BLOCKED("PRODUCT_409_003", "存在关联子分类或商品，不可删除", 409),
    AREA_NOT_ALLOWED("PRODUCT_422_001", "收货地区不支持销售该商品", 422),
    MOQ_NOT_MET("PRODUCT_422_002", "未达到起订量（MOQ）", 422),
    MIX_RULE_NOT_MET("PRODUCT_422_003", "不满足混批规则", 422),
    GIFT_NOT_SELLABLE("PRODUCT_422_004", "未满足买赠条件，赠品不可单独下单", 422),
    INVALID_PARAM("PRODUCT_422_005", "商品参数配置不合法", 422);

    private final String code;
    private final String message;
    private final int httpStatus;

    ProductErrorCode(String code, String message, int httpStatus) {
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
