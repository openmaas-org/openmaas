/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.maas.gateway.config.AuthProperties;
import io.jsonwebtoken.Claims;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 网关鉴权全局过滤器。
 *
 * <p>分层：gateway/security。校验 Bearer JWT，成功后注入 {@code X-Tenant-Id}/{@code X-User-Id}；
 * 白名单（actuator/auth/WS 握手）放行（WS 由 runtime AUTH 帧鉴权）。</p>
 */
@Component
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    /** 白名单前缀。 */
    private static final List<String> WHITELIST =
            List.of("/actuator", "/api/v1/auth", "/api/v1/system/public-config", "/internal/auth", "/internal/gpu", "/internal/compress-quality", "/api/v1/nodes/install-script",
                    "/api/v1/inference/chat", "/api/v1/pipeline/triggers/webhook/", "/v1/");

    private final AuthProperties properties;
    private final JwtTokenService jwtTokenService;
    private final PermissionClient permissionClient;

    public AuthGlobalFilter(AuthProperties properties, JwtTokenService jwtTokenService,
                            PermissionClient permissionClient) {
        this.properties = properties;
        this.jwtTokenService = jwtTokenService;
        this.permissionClient = permissionClient;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!properties.isEnabled()) {
            return chain.filter(exchange);
        }
        String path = exchange.getRequest().getPath().value();
        // 运行时 WS 由 AUTH 帧鉴权；容器终端 WS 走网关鉴权（支持 ?token=）
        boolean runtimeWs = path.startsWith("/ws/") && !path.startsWith("/ws/containers");
        if (WHITELIST.stream().anyMatch(path::startsWith) || runtimeWs) {
            return chain.filter(exchange);
        }
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null) {
            String qToken = exchange.getRequest().getQueryParams().getFirst("token");
            if (qToken != null && !qToken.isBlank()) {
                authorization = "Bearer " + qToken;
            }
        }
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return unauthorized(exchange, "缺少 Bearer Token");
        }
        try {
            Claims claims = jwtTokenService.parse(authorization.substring("Bearer ".length()));
            long tenantId = claims.get(JwtTokenService.CLAIM_TENANT, Number.class) == null
                    ? properties.getDefaultTenantId()
                    : claims.get(JwtTokenService.CLAIM_TENANT, Number.class).longValue();
            // 强制改密：仅放行鉴权与自助改密接口
            Boolean mustChange = claims.get(JwtTokenService.CLAIM_MUST_CHANGE, Boolean.class);
            if (Boolean.TRUE.equals(mustChange)
                    && !path.startsWith("/api/v1/auth") && !path.startsWith("/api/v1/admin/me")) {
                return forbidden(exchange, "请先修改初始密码");
            }
            String role = claims.get(JwtTokenService.CLAIM_ROLE, String.class);
            String roleCode = role == null ? "USER" : role;
            // 权限拦截开关与角色权限（如管理员已开启），经请求头下发到业务服务
            long finalTenantId = tenantId;
            String subject = claims.getSubject();
            Number userIdClaim = claims.get(JwtTokenService.CLAIM_USER_ID, Number.class);
            String userId = userIdClaim == null || userIdClaim.longValue() <= 0
                    ? subject : String.valueOf(userIdClaim.longValue());
            return permissionClient.resolve(finalTenantId, roleCode).flatMap(permission -> {
                ServerHttpRequest mutated = exchange.getRequest().mutate()
                        .header("X-Tenant-Id", String.valueOf(finalTenantId))
                        .header("X-User-Id", userId)
                        .header("X-Username", subject)
                        .header("X-User-Role", roleCode)
                        .header("X-Permission-Enabled", String.valueOf(permission.enabled()))
                        .header("X-User-Permissions", permission.permissions())
                        .build();
                return chain.filter(exchange.mutate().request(mutated).build());
            });
        } catch (Exception ex) {
            return unauthorized(exchange, "无效或过期的 Token");
        }
    }

    @Override
    public int getOrder() {
        return -100;
    }

    private Mono<Void> forbidden(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"code\":40301,\"message\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body = ("{\"code\":40100,\"message\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
