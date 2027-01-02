package com.beverage.platform.common.util;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;

/**
 * 后台只读分页列表参数规范化：page 从 1 开始，size 默认 20、最大 100。
 */
public final class PageUtils {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private PageUtils() {
    }

    public static int normalizePage(Integer page) {
        int p = page == null ? 1 : page;
        if (p < 1) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "page 必须大于 0");
        }
        return p;
    }

    public static int normalizeSize(Integer size) {
        int s = size == null ? DEFAULT_SIZE : size;
        if (s < 1 || s > MAX_SIZE) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "size 取值范围 1~" + MAX_SIZE);
        }
        return s;
    }

    public static long offset(int page, int size) {
        return (long) (page - 1) * size;
    }
}
