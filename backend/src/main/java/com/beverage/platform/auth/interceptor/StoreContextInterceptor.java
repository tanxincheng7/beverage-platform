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
 * 门店上下文拦截器：
 * - 仅对标注 @RequireStoreMember / @RequireStoreOwner 的 Handler 生效（方法级注解优先于类级注解）；
 * - 通过后把 StoreContext 写入 StoreContextHolder；
 * - preHandle 抛异常（preHandle 失败不会触发 afterCompletion）与 afterCompletion 均兜底清理线程变量。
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
        boolean methodOwner = hasAnnotation(handlerMethod.getMethod(), RequireStoreOwner.class);
        boolean methodMember = methodOwner
                || hasAnnotation(handlerMethod.getMethod(), RequireStoreMember.class);
        boolean requireOwner;
        boolean requireMember;
        if (methodMember) {
            // 方法级注解优先（方法标 @RequireStoreMember 时不受类级 @RequireStoreOwner 覆盖）
            requireOwner = methodOwner;
            requireMember = true;
        } else {
            requireOwner = hasAnnotation(handlerMethod.getBeanType(), RequireStoreOwner.class);
            requireMember = requireOwner
                    || hasAnnotation(handlerMethod.getBeanType(), RequireStoreMember.class);
        }
        if (!requireMember) {
            return true;
        }
        try {
            if (requireOwner) {
                storeAuthFacade.requireCurrentStoreOwner();
            } else {
                storeAuthFacade.requireCurrentStoreMember();
            }
            return true;
        } catch (RuntimeException e) {
            StoreContextHolder.clear();
            throw e;
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        StoreContextHolder.clear();
    }

    private boolean hasAnnotation(java.lang.reflect.AnnotatedElement element, Class<? extends Annotation> annotationType) {
        return AnnotatedElementUtils.hasAnnotation(element, annotationType);
    }
}
