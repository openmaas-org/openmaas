/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 租户与链路追踪上下文过滤器。
 *
 * <p>分层：common-web（adapter 横切）。从请求头解析 {@code X-Tenant-Id} 与
 * {@code X-Trace-Id}，写入 {@link TenantContext} / {@link TraceIdHolder}，请求结束务必清理，
 * 避免线程池复用时串租户。</p>
 */
public class TenantContextFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantContextFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        try {
            TenantContext.set(parseTenantId(request.getHeader(TenantContext.TENANT_HEADER)));
            String traceId = TraceIdHolder.getOrCreate();
            String headerTraceId = request.getHeader(TraceIdHolder.TRACE_HEADER);
            if (headerTraceId != null && !headerTraceId.isBlank()) {
                TraceIdHolder.set(headerTraceId);
                traceId = headerTraceId;
            }
            response.setHeader(TraceIdHolder.TRACE_HEADER, traceId);
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
            TraceIdHolder.clear();
        }
    }

    /**
     * 解析租户头；缺失或非法时回落到默认租户，保证私有化单租户可用。
     *
     * @param raw 请求头原始值
     * @return 租户 ID
     */
    private Long parseTenantId(String raw) {
        if (raw == null || raw.isBlank()) {
            return TenantContext.DEFAULT_TENANT_ID;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            log.warn("invalid tenant header '{}', fallback to default", raw);
            return TenantContext.DEFAULT_TENANT_ID;
        }
    }
}
