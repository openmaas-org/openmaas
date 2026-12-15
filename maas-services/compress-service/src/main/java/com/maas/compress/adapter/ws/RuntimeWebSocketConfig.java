/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * WebSocket 配置。
 *
 * <p>分层：adapter/ws。注册 {@code /ws/compress} 端点与握手拦截器。</p>
 */
@Configuration
@EnableWebSocket
public class RuntimeWebSocketConfig implements WebSocketConfigurer {

    private final RuntimeWebSocketEndpoint endpoint;
    private final RuntimeHandshakeInterceptor handshakeInterceptor;

    public RuntimeWebSocketConfig(RuntimeWebSocketEndpoint endpoint,
                                  RuntimeHandshakeInterceptor handshakeInterceptor) {
        this.endpoint = endpoint;
        this.handshakeInterceptor = handshakeInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(endpoint, "/ws/compress")
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns("*");
    }

    /** 单帧上限 1MB，空闲超时放宽。 */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(1024 * 1024);
        container.setMaxSessionIdleTimeout(3_600_000L);
        return container;
    }
}
