/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 权限校验拦截器（模块×操作）。
 *
 * <p>分层：common-web。开关由网关经 {@code X-Permission-Enabled} 下发（默认关闭）；
 * 权限集由网关经 {@code X-User-Permissions}（JSON：模块→操作数组）下发；平台管理员放行。</p>
 */
public class PermissionInterceptor implements HandlerInterceptor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RequirePermission annotation = method.getMethodAnnotation(RequirePermission.class);
        if (annotation == null) {
            annotation = method.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (annotation == null) {
            return true;
        }
        if (!"true".equalsIgnoreCase(request.getHeader("X-Permission-Enabled"))) {
            return true;
        }
        UserContext context = UserContext.get();
        if (context != null && UserContext.ROLE_PLATFORM_ADMIN.equals(context.getRole())) {
            return true;
        }
        String permissions = request.getHeader("X-User-Permissions");
        if (permissions != null && hasPermission(permissions, annotation.module(), annotation.action())) {
            return true;
        }
        throw new BizException(ErrorCode.FORBIDDEN,
                "无权执行 " + annotation.module() + ":" + annotation.action());
    }

    private boolean hasPermission(String permissions, String module, String action) {
        try {
            JsonNode node = MAPPER.readTree(permissions);
            if (node.path("*").isArray()
                    && (contains(node.path("*"), "*") || contains(node.path("*"), action))) {
                return true;
            }
            JsonNode actions = node.path(module);
            return actions.isArray() && (contains(actions, "*") || contains(actions, action));
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean contains(JsonNode array, String value) {
        for (JsonNode item : array) {
            if (value.equals(item.asText())) {
                return true;
            }
        }
        return false;
    }
}
