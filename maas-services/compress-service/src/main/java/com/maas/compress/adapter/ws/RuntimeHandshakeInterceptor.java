/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WS 握手拦截器。
 *
 * <p>分层：adapter/ws。握手阶段读取租户与链路头写入会话属性。</p>
 */
@Component
public class RuntimeHandshakeInterceptor implements HandshakeInterceptor {

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        attributes.put("maasTenantId", firstHeader(request, "X-Tenant-Id"));
        attributes.put("maasTraceId", firstHeader(request, "X-Trace-Id"));
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无需处理
    }

    private String firstHeader(ServerHttpRequest request, String name) {
        String value = request.getHeaders().getFirst(name);
        return (value == null || value.isBlank()) ? null : value;
    }
}
