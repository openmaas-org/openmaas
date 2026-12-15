/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * 内部会话撤销接口：供 admin-service 在禁用用户/改密/角色变更时调用。
 *
 * <p>分层：gateway/security。仅集群内调用；配置 MAAS_INTERNAL_TOKEN 后强制校验。</p>
 */
@RestController
@RequestMapping("/internal/auth")
public class InternalSessionController {

    private final RefreshSessionService sessions;
    private final String internalToken;

    public InternalSessionController(RefreshSessionService sessions,
                                     @Value("${maas.internal.token:}") String internalToken) {
        this.sessions = sessions;
        this.internalToken = internalToken;
    }

    /** 撤销用户全部 refresh session。 */
    @PostMapping("/sessions/revoke")
    public Mono<Map<String, Object>> revoke(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestBody RevokeRequest request) {
        if (!authorized(token)) {
            return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "内部令牌无效"));
        }
        if (request.tenantId() == null || request.username() == null || request.username().isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "tenantId/username 必填"));
        }
        return sessions.revokeUser(request.tenantId(), request.username())
                .thenReturn(Map.<String, Object>of("ok", true));
    }

    private boolean authorized(String token) {
        if (internalToken == null || internalToken.isBlank()) {
            return true;
        }
        if (token == null) return false;
        return MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8),
                internalToken.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 撤销请求。
     *
     * @param tenantId 租户
     * @param username 用户名
     */
    public record RevokeRequest(Long tenantId, String username) {
    }
}
