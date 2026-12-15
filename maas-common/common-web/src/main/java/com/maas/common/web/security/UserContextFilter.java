/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import com.maas.common.core.audit.AuditUser;

import java.io.IOException;

/**
 * 从网关注入的请求头解析用户上下文。
 *
 * <p>分层：common-web。读取 {@code X-User-Id}/{@code X-Username}/{@code X-User-Role}/{@code X-Tenant-Id}。</p>
 */
public class UserContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            String userId = request.getHeader("X-User-Id");
            String username = request.getHeader("X-Username");
            String role = request.getHeader("X-User-Role");
            String tenant = request.getHeader("X-Tenant-Id");
            Long tenantId = tenant == null || tenant.isBlank() ? null : Long.valueOf(tenant);
            if (userId != null || username != null || role != null) {
                UserContext.set(new UserContext(userId, username, role, tenantId));
                AuditUser.set(userId, username);
            }
            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
            AuditUser.clear();
        }
    }
}
