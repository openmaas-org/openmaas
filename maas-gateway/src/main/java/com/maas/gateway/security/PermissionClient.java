/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.gateway.config.AuthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 权限解析客户端（响应式）：向 admin-service 查询角色生效权限与拦截开关（带 TTL 缓存）。
 *
 * <p>分层：gateway/security。查询失败时按“开启拦截且无权限”处理（fail-closed）；
 * 平台管理员由业务侧拦截器放行，不受此影响。</p>
 */
@Component
public class PermissionClient {

    private static final Logger log = LoggerFactory.getLogger(PermissionClient.class);
    private static final long TTL_MILLIS = 10_000L;
    /** 关闭拦截的默认值（未配置 admin-service 时）。 */
    public static final CacheEntry DISABLED = new CacheEntry(false, "{}", 0L);
    /** 查询失败：开启拦截且无权限（fail-closed）。 */
    public static final CacheEntry FAIL_CLOSED = new CacheEntry(true, "{}", 0L);

    private final WebClient client;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /** 权限缓存条目。 */
    public record CacheEntry(boolean enabled, String permissions, long expiresAt) {
    }

    public PermissionClient(AuthProperties properties, WebClient.Builder builder) {
        this.client = properties.getAdminUri().isBlank()
                ? null : builder.baseUrl(properties.getAdminUri()).build();
    }

    /**
     * 解析角色权限（响应式）。
     *
     * @param tenantId 租户
     * @param role     角色码
     * @return 生效权限；不可用时返回 {@link #DISABLED}
     */
    public Mono<CacheEntry> resolve(long tenantId, String role) {
        if (client == null || role == null) {
            return Mono.just(DISABLED);
        }
        String key = tenantId + ":" + role;
        CacheEntry cached = cache.get(key);
        if (cached != null && cached.expiresAt() > System.currentTimeMillis()) {
            return Mono.just(cached);
        }
        return client.get()
                .uri(uri -> uri.path("/internal/admin/permissions")
                        .queryParam("tenantId", tenantId).queryParam("role", role).build())
                .retrieve().bodyToMono(JsonNode.class)
                .timeout(Duration.ofSeconds(3))
                .map(body -> toEntry(body, key))
                .onErrorResume(ex -> {
                    log.warn("[GATEWAY PERMISSION] resolve failed role={}: {}", role, ex.getMessage());
                    return Mono.just(FAIL_CLOSED);
                });
    }

    private CacheEntry toEntry(JsonNode body, String key) {
        JsonNode data = body == null ? null : body.path("data");
        if (data == null || !data.isObject()) {
            return DISABLED;
        }
        CacheEntry entry = new CacheEntry(data.path("enabled").asBoolean(false),
                data.path("permissions").asText("{}"),
                System.currentTimeMillis() + TTL_MILLIS);
        cache.put(key, entry);
        return entry;
    }
}
