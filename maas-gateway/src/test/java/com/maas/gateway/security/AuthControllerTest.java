/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.maas.gateway.config.AuthProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** 登录接口：禁止默认 admin/admin 静态回退。 */
class AuthControllerTest {

    private AuthController controller(String staticPassword) {
        AuthProperties props = new AuthProperties();
        props.setSecret("unit-test-secret-please-change-32bytes");
        props.setUsername("admin");
        props.setPassword(staticPassword);
        props.setAdminUri("");
        RefreshSessionService sessions = Mockito.mock(RefreshSessionService.class);
        when(sessions.create(anyLong(), anyString(), anyString(), anyLong(), anyBoolean(), anyBoolean()))
                .thenReturn(Mono.just(new RefreshSessionService.Issued(
                        new RefreshSessionService.RefreshSession("sid", 0L, "admin", 0L,
                                "PLATFORM_ADMIN", false, false, 0L, Long.MAX_VALUE,
                                "hash", null, 0L), "sid.secret", -1)));
        return new AuthController(props, new JwtTokenService(props), sessions, WebClient.builder());
    }

    @Test
    @DisplayName("默认空密码时 admin/admin 被拒绝")
    void defaultAdminPasswordRejected() {
        AuthController controller = controller("");
        assertThrows(ResponseStatusException.class, () -> controller.token(
                Map.of("username", "admin", "password", "admin"), null).block());
    }

    @Test
    @DisplayName("显式配置强密码后静态账号可用")
    void explicitStaticPasswordAccepted() {
        AuthController controller = controller("Strong@12345");
        Map<String, Object> response = controller.token(
                Map.of("username", "admin", "password", "Strong@12345"), null).block();
        assertEquals("PLATFORM_ADMIN", response.get("role"));
    }
}
