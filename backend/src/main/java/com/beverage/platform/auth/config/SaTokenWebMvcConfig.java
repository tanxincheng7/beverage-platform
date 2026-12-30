package com.beverage.platform.auth.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;

/**
 * 全局 Sa-Token 拦截器：
 * - 所有 /api/** 请求先校验登录（登录接口除外）；
 * - SaInterceptor 默认开启注解鉴权（@SaCheckPermission / @SaCheckRole 等）。
 */
@Configuration
public class SaTokenWebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/v1/auth/login");
    }
}
