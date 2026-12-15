/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.ws;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

/**
 * 节点代理 WS 配置（{@code /ws/node-agent}）。
 *
 * <p>分层：adapter/ws。</p>
 */
@Configuration
@EnableWebSocket
public class NodeAgentWebSocketConfig implements WebSocketConfigurer {

    private final NodeAgentWebSocketEndpoint endpoint;
    private final ContainerExecWebSocketHandler containerExecHandler;

    public NodeAgentWebSocketConfig(NodeAgentWebSocketEndpoint endpoint,
                                    ContainerExecWebSocketHandler containerExecHandler) {
        this.endpoint = endpoint;
        this.containerExecHandler = containerExecHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(endpoint, "/ws/node-agent").setAllowedOriginPatterns("*");
        registry.addHandler(containerExecHandler, "/ws/containers/exec").setAllowedOriginPatterns("*");
    }

    /** 单帧上限 1MB。 */
    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(1024 * 1024);
        container.setMaxSessionIdleTimeout(3_600_000L);
        return container;
    }
}
