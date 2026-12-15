/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.logging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.stream.Collectors;

/**
 * 网关端到端链路日志。
 *
 * <p>分层：gateway/logging。记录请求到达、路由转发目标与响应耗时；仅打印 X-* 头，
 * 不打印 Authorization/token 等敏感信息。</p>
 */
@Component
public class GatewayLoggingGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(GatewayLoggingGlobalFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        long start = System.currentTimeMillis();
        ServerHttpRequest request = exchange.getRequest();
        String method = request.getMethod().name();
        String path = request.getURI().getPath();
        log.debug("[GATEWAY REQUEST] method={} uri={} headers={}",
                method, request.getURI(), xHeaders(request));
        return chain.filter(exchange).doFinally(signal -> {
            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            URI target = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_REQUEST_URL_ATTR);
            HttpStatusCode status = exchange.getResponse().getStatusCode();
            log.debug("[GATEWAY ROUTE] from={} to={} serviceId={}",
                    path, target, route == null ? null : route.getId());
            log.debug("[GATEWAY RESPONSE] method={} uri={} status={} durationMs={}",
                    method, path, status == null ? null : status.value(), System.currentTimeMillis() - start);
        });
    }

    @Override
    public int getOrder() {
        return -200;
    }

    /** 敏感头（值为脱敏占位），避免日志泄露凭证/权限明细。 */
    private static final java.util.Set<String> SENSITIVE = java.util.Set.of(
            "authorization", "cookie", "set-cookie", "token", "x-user-permissions");

    /** 仅保留 X-* 头；敏感头值以 *** 脱敏。（package-private 供单测） */
    String xHeaders(ServerHttpRequest request) {
        HttpHeaders headers = request.getHeaders();
        return headers.keySet().stream()
                .filter(name -> name.toLowerCase().startsWith("x-"))
                .map(name -> {
                    String value = SENSITIVE.contains(name.toLowerCase())
                            ? "***" : String.join(",", headers.getOrEmpty(name));
                    return name + "=" + value;
                })
                .collect(Collectors.joining(",", "{", "}"));
    }
}
