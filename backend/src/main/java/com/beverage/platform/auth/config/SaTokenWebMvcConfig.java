package com.beverage.platform.auth.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.beverage.platform.auth.interceptor.StoreContextInterceptor;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;

/**
 * 全局拦截器链：
 * 1. SaTokenInterceptor：所有 /api/** 请求先校验登录（登录接口除外），并执行 @SaCheckPermission / @SaCheckRole 注解鉴权；
 * 2. StoreContextInterceptor：对 @RequireStoreMember / @RequireStoreOwner 标注的 Handler 解析门店鉴权上下文。
 */
@Configuration
public class SaTokenWebMvcConfig implements WebMvcConfigurer {

    private final StoreContextInterceptor storeContextInterceptor;

    public SaTokenWebMvcConfig(StoreContextInterceptor storeContextInterceptor) {
        this.storeContextInterceptor = storeContextInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/v1/auth/login", "/api/v1/auth/login/wechat",
                        "/api/v1/payments/notify/**");
        registry.addInterceptor(storeContextInterceptor)
                .addPathPatterns("/api/**");
    }
}
