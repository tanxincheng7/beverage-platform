package com.beverage.platform.auth.interceptor;

import java.lang.annotation.Annotation;

import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.beverage.platform.auth.facade.StoreAuthFacade;
import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.annotation.RequireStoreOwner;
import com.beverage.platform.common.context.StoreContextHolder;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 门店上下文拦截器：仅对标注 @RequireStoreMember / @RequireStoreOwner 的 Handler 生效；
 * 通过后把 StoreContext 写入 StoreContextHolder，afterCompletion 无条件清理线程变量。
 * 登录校验与 @SaCheckRole 等注解鉴权由前序 SaInterceptor 负责。
 */
@Component
public class StoreContextInterceptor implements HandlerInterceptor {

    private final StoreAuthFacade storeAuthFacade;

    public StoreContextInterceptor(StoreAuthFacade storeAuthFacade) {
        this.storeAuthFacade = storeAuthFacade;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        boolean requireOwner = hasAnnotation(handlerMethod, RequireStoreOwner.class);
        boolean requireMember = requireOwner || hasAnnotation(handlerMethod, RequireStoreMember.class);
        if (!requireMember) {
            return true;
        }
        if (requireOwner) {
            storeAuthFacade.requireCurrentStoreOwner();
        } else {
            storeAuthFacade.requireCurrentStoreMember();
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        StoreContextHolder.clear();
    }

    private boolean hasAnnotation(HandlerMethod handlerMethod, Class<? extends Annotation> annotationType) {
        return AnnotatedElementUtils.hasAnnotation(handlerMethod.getMethod(), annotationType)
                || AnnotatedElementUtils.hasAnnotation(handlerMethod.getBeanType(), annotationType);
    }
}
