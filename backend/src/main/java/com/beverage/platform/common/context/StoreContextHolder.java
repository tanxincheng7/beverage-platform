package com.beverage.platform.common.context;

/**
 * 请求级门店上下文持有器：由 auth 模块拦截器在鉴权通过后写入，请求结束（afterCompletion）必须清理。
 */
public final class StoreContextHolder {

    private static final ThreadLocal<StoreContext> HOLDER = new ThreadLocal<>();

    private StoreContextHolder() {
    }

    public static void set(StoreContext context) {
        HOLDER.set(context);
    }

    public static StoreContext get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
