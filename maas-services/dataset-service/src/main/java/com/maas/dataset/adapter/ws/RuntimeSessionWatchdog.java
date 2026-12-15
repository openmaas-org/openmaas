/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.ws;

import com.maas.dataset.adapter.ws.config.RuntimeWsProperties;
import com.maas.dataset.app.service.DatasetImportAppService;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

/**
 * 运行时会话巡检。
 *
 * <p>分层：adapter/ws。周期检查：AUTH 超时关闭未鉴权连接；心跳超时置节点离线并
 * 把在途 running 任务置 failed（可重新拉取）。</p>
 */
@Component
public class RuntimeSessionWatchdog {

    private static final Logger log = LoggerFactory.getLogger(RuntimeSessionWatchdog.class);

    private final RuntimeWebSocketEndpoint endpoint;
    private final RuntimeSessionRegistry registry;
    private final RuntimeWsProperties properties;
    private final DatasetImportAppService importService;

    public RuntimeSessionWatchdog(RuntimeWebSocketEndpoint endpoint, RuntimeSessionRegistry registry,
                                  RuntimeWsProperties properties, DatasetImportAppService importService) {
        this.endpoint = endpoint;
        this.registry = registry;
        this.properties = properties;
        this.importService = importService;
    }

    /** 每 30 秒巡检一次。 */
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

    /** 节点离线处理。 */
    private void handleOffline(RuntimeSession session) {
        registry.unregister(session);
        session.close(new CloseStatus(4009, "HEARTBEAT_TIMEOUT"));
        log.warn("[HUB NODE OFFLINE] nodeId={} tenantId={} lastHeartbeatAt={}",
                session.getNodeId(), session.getTenantId(), session.getLastHeartbeatAt());
        TenantContext.set(session.getTenantId());
        try {
            importService.failRunningTasks("dataset-importer node offline: " + session.getNodeId());
        } finally {
            TenantContext.clear();
        }
    }
}
