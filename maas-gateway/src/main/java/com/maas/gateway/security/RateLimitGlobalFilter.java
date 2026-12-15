/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.maas.gateway.config.RateLimitProperties;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 网关限流全局过滤器（Redis 固定窗口计数）。
 *
 * <p>分层：gateway/security。按 租户/用户/IP + 路径 计数；超过 burstCapacity 返回 429。</p>
 */
@Component
public class RateLimitGlobalFilter implements GlobalFilter, Ordered {

    private final RateLimitProperties properties;
    private final ReactiveStringRedisTemplate redisTemplate;

    public RateLimitGlobalFilter(RateLimitProperties properties,
                                 ReactiveStringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!properties.isEnabled()) {
            return chain.filter(exchange);
        }
        String path = exchange.getRequest().getPath().value();
        if (isExcluded(path)) {
            return chain.filter(exchange);
        }
        // 时间窗口桶键：窗口滚动即换新键，杜绝“无 TTL 计数永久累积”。
        long window = Math.max(1, properties.getWindowSeconds());
        long bucket = System.currentTimeMillis() / 1000 / window;
        String key = rateLimitKey(clientKey(exchange.getRequest()), path, bucket);
        return redisTemplate.opsForValue().increment(key)
                .flatMap(count -> {
                    Mono<Boolean> expire = count == 1
                            ? redisTemplate.expire(key, Duration.ofSeconds(window + 1))
                            : Mono.just(true);
                    return expire.then(count > properties.getBurstCapacity()
                            ? tooMany(exchange)
                            : chain.filter(exchange));
                });
    }

    @Override
    public int getOrder() {
        return -90;
    }

    /** 是否排除限流（前缀匹配）。 */
    boolean isExcluded(String path) {
        if (properties.getExcludePaths() == null || path == null) {
            return false;
        }
        for (String prefix : properties.getExcludePaths()) {
            if (prefix != null && !prefix.isBlank() && path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 限流键（含窗口桶）。 */
    String rateLimitKey(String client, String path, long bucket) {
        return "maas:rl:" + client + ":" + path + ":" + bucket;
    }

    /** 限流维度：X-Tenant-Id/X-User-Id/IP。 */
    private String clientKey(ServerHttpRequest request) {
        String tenant = request.getHeaders().getFirst("X-Tenant-Id");
        String user = request.getHeaders().getFirst("X-User-Id");
        if (user != null && !user.isBlank()) {
            return user;
        }
        if (tenant != null && !tenant.isBlank()) {
            return "tenant-" + tenant;
        }
        return request.getRemoteAddress() == null
                ? "unknown" : request.getRemoteAddress().getAddress().getHostAddress();
    }

    private Mono<Void> tooMany(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = "{\"code\":42900,\"message\":\"请求过于频繁\"}".getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
