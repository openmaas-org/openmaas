/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.ws.config.RuntimeWsProperties;
import com.maas.compress.app.service.CompressJobDispatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

/**
 * 运行时会话巡检。
 *
 * <p>分层：adapter/ws。AUTH 超时关闭；心跳超时置节点离线并把 running 任务置 failed。</p>
 */
@Component
public class RuntimeSessionWatchdog {

    private static final Logger log = LoggerFactory.getLogger(RuntimeSessionWatchdog.class);

    private final RuntimeWebSocketEndpoint endpoint;
    private final RuntimeSessionRegistry registry;
    private final RuntimeWsProperties properties;
    private final CompressJobDispatchService dispatchService;

    public RuntimeSessionWatchdog(RuntimeWebSocketEndpoint endpoint, RuntimeSessionRegistry registry,
                                  RuntimeWsProperties properties, CompressJobDispatchService dispatchService) {
        this.endpoint = endpoint;
        this.registry = registry;
        this.properties = properties;
        this.dispatchService = dispatchService;
    }

    /** 每 30 秒巡检。 */
    @Scheduled(fixedDelay = 30_000L)
    public void scan() {
        long now = System.currentTimeMillis();
        for (RuntimeSession session : endpoint.sessions()) {
            if (session.isAuthExpired(now, properties.getAuthTimeoutSeconds())) {
                session.close(new CloseStatus(4008, "AUTH_TIMEOUT"));
                continue;
            }
            if (session.isAuthenticated()
                    && session.isHeartbeatExpired(now, properties.getHeartbeatTimeoutSeconds())) {
                handleOffline(session);
            }
        }
    }

    private void handleOffline(RuntimeSession session) {
        registry.unregister(session);
        session.close(new CloseStatus(4009, "HEARTBEAT_TIMEOUT"));
        log.warn("[HUB NODE OFFLINE] nodeId={} tenantId={} lastHeartbeatAt={}",
                session.getNodeId(), session.getTenantId(), session.getLastHeartbeatAt());
        TenantContext.set(session.getTenantId());
        try {
            dispatchService.failRunningOnNodeOffline("compressor node offline: " + session.getNodeId());
        } finally {
            TenantContext.clear();
        }
    }
}
