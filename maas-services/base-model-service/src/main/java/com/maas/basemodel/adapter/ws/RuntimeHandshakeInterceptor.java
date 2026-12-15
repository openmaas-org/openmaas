/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WS 握手拦截器。
 *
 * <p>分层：adapter/ws。握手阶段从请求头读取租户与链路 ID 写入会话属性；
 * 业务鉴权仍走首帧 AUTH（避免 token 出现在 URL）。</p>
 */
@Component
public class RuntimeHandshakeInterceptor implements HandshakeInterceptor {

    /** 会话属性：租户头。 */
    public static final String ATTR_TENANT = "maasTenantId";

    /** 会话属性：链路头。 */
    public static final String ATTR_TRACE = "maasTraceId";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        attributes.put(ATTR_TENANT, firstHeader(request, "X-Tenant-Id"));
        attributes.put(ATTR_TRACE, firstHeader(request, "X-Trace-Id"));
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无需处理
    }

    /** 取首个请求头值，无则返回 null。 */
    private String firstHeader(ServerHttpRequest request, String name) {
        String value = request.getHeaders().getFirst(name);
        return (value == null || value.isBlank()) ? null : value;
    }
}
