/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web.security;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;

/**
 * 角色校验拦截器。
 *
 * <p>分层：common-web。方法标注优先于类标注；平台管理员始终放行。</p>
 */
public class RoleInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequireRole annotation = method.getMethodAnnotation(RequireRole.class);
        if (annotation == null) {
            annotation = method.getBeanType().getAnnotation(RequireRole.class);
        }
        if (annotation == null) {
            return true;
        }
        UserContext context = UserContext.get();
        String role = context == null ? null : context.getRole();
        if (UserContext.ROLE_PLATFORM_ADMIN.equals(role)) {
            return true;
        }
        if (role != null && Arrays.asList(annotation.value()).contains(role)) {
            return true;
        }
        throw new BizException(ErrorCode.FORBIDDEN, "无权访问该资源");
    }
}
