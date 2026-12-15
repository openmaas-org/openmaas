/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.gateway.config.AuthProperties;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;

/**
 * 登录接口：优先 admin-service 账号校验，回退静态账号。
 *
 * <p>分层：gateway/security。签发含 {@code role}/{@code tenantId} 的 JWT。</p>
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthProperties properties;
    private final JwtTokenService jwtTokenService;
    private final RefreshSessionService refreshSessions;
    private final WebClient webClient;

    public AuthController(AuthProperties properties, JwtTokenService jwtTokenService,
                          RefreshSessionService refreshSessions,
                          WebClient.Builder webClientBuilder) {
        this.properties = properties;
        this.jwtTokenService = jwtTokenService;
        this.refreshSessions = refreshSessions;
        this.webClient = properties.getAdminUri().isBlank()
                ? null : webClientBuilder.baseUrl(properties.getAdminUri()).build();
    }

    /**
     * 登录换取 token。
     *
     * @param body {username,password,tenantCode?,tenantDomain?}
     * @return {token,tokenType,expiresIn,tenantId}
     */
    @PostMapping("/token")
    public Mono<Map<String, Object>> token(@RequestBody Map<String, Object> body,
                                            ServerWebExchange exchange) {
        String username = text(body.get("username"));
        String password = text(body.get("password"));
        String tenantCode = text(body.get("tenantCode"));
        String tenantDomain = text(body.get("tenantDomain"));
        boolean remember = Boolean.parseBoolean(text(body.get("remember")));
        if (staticLoginEnabled(username, password)) {
            return issueResponse(0L, username, properties.getStaticRole(),
                    properties.getDefaultTenantId(), false, remember, exchange);
        }
        if (webClient == null) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误"));
        }
        return webClient.post().uri("/internal/auth/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("tenantId", properties.getDefaultTenantId(),
                        "tenantCode", tenantCode,
                        "tenantDomain", tenantDomain,
                        "username", username,
                        "password", password))
                .retrieve()
                .bodyToMono(JsonNode.class)
                .flatMap(node -> {
                    JsonNode data = node.path("data");
                    if (!data.isObject()) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED, "用户名或密码错误"));
                    }
                    return issueResponse(data.path("userId").asLong(0), data.path("username").asText(),
                            data.path("role").asText("USER"), data.path("tenantId").asLong(0),
                            data.path("mustChangePassword").asBoolean(false), remember, exchange);
                })
                .onErrorResume(ex -> Mono.error(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "用户名或密码错误")));
    }

    /** 使用 refresh cookie 换取新的 access token。 */
    @PostMapping("/refresh")
    public Mono<Map<String, Object>> refresh(ServerWebExchange exchange) {
        String cookie = readRefreshCookie(exchange);
        return refreshSessions.rotate(cookie)
                .map(issued -> {
                    writeRefreshCookie(exchange, issued);
                    return response(issued.session().userId(), issued.session().username(),
                            issued.session().role(), issued.session().tenantId(),
                            issued.session().mustChangePassword());
                });
    }

    /** 注销当前 refresh session。 */
    @PostMapping("/logout")
    public Mono<Map<String, Object>> logout(ServerWebExchange exchange) {
        String cookie = readRefreshCookie(exchange);
        return refreshSessions.revoke(cookie)
                .then(Mono.fromSupplier(() -> {
                    clearRefreshCookie(exchange);
                    return Map.<String, Object>of("ok", true);
                }));
    }

    private Mono<Map<String, Object>> issueResponse(long userId, String username, String role,
                                                     long tenantId, boolean mustChangePassword,
                                                     boolean remember, ServerWebExchange exchange) {
        return refreshSessions.create(userId, username, role, tenantId, mustChangePassword, remember)
                .map(issued -> {
                    writeRefreshCookie(exchange, issued);
                    return response(userId, username, role, tenantId, mustChangePassword);
                });
    }

    private String readRefreshCookie(ServerWebExchange exchange) {
        HttpCookie cookie = exchange.getRequest().getCookies().getFirst(properties.getRefreshCookieName());
        return cookie == null ? null : cookie.getValue();
    }

    private void writeRefreshCookie(ServerWebExchange exchange, RefreshSessionService.Issued issued) {
        if (exchange == null) return;
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie
                .from(properties.getRefreshCookieName(), issued.cookieValue())
                .httpOnly(true)
                .secure(properties.isRefreshCookieSecure())
                .sameSite(properties.getRefreshCookieSameSite())
                .path("/api/v1/auth");
        if (issued.cookieMaxAgeSeconds() >= 0) {
            builder.maxAge(Duration.ofSeconds(issued.cookieMaxAgeSeconds()));
        }
        exchange.getResponse().addCookie(builder.build());
    }

    private void clearRefreshCookie(ServerWebExchange exchange) {
        if (exchange == null) return;
        exchange.getResponse().addCookie(ResponseCookie
                .from(properties.getRefreshCookieName(), "")
                .httpOnly(true)
                .secure(properties.isRefreshCookieSecure())
                .sameSite(properties.getRefreshCookieSameSite())
                .path("/api/v1/auth")
                .maxAge(Duration.ZERO)
                .build());
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 静态账号仅在显式配置强密码时启用；禁止 admin/admin 回退。 */
    private boolean staticLoginEnabled(String username, String password) {
        String configured = properties.getPassword();
        return configured != null && !configured.isBlank()
                && !"admin".equalsIgnoreCase(configured)
                && properties.getUsername().equals(username)
                && configured.equals(password);
    }

    private Map<String, Object> response(String username, String role, long tenantId) {
        return response(0L, username, role, tenantId, false);
    }

    private Map<String, Object> response(long userId, String username, String role, long tenantId,
                                         boolean mustChangePassword) {
        return Map.of(
                "token", jwtTokenService.issue(username, userId, role, tenantId, mustChangePassword),
                "tokenType", "Bearer",
                "expiresIn", properties.getExpireSeconds(),
                "tenantId", tenantId,
                "userId", userId,
                "role", role,
                "mustChangePassword", mustChangePassword);
    }
}
