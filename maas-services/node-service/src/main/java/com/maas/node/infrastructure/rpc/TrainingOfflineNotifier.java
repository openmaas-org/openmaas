/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.rpc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 节点离线通知 training-orchestration（P4，尽力而为）。
 *
 * <p>分层：infrastructure/rpc。training-url 为空时跳过（不破坏独立部署）。</p>
 */
@Component
public class TrainingOfflineNotifier {

    private static final Logger log = LoggerFactory.getLogger(TrainingOfflineNotifier.class);

    private final RestClient client;
    private final String token;
    private final boolean enabled;

    public TrainingOfflineNotifier(@Value("${maas.node.training-url:}") String baseUrl,
                                   @Value("${maas.internal-token:}") String token) {
        this.enabled = baseUrl != null && !baseUrl.isBlank();
        this.token = token == null ? "" : token;
        this.client = this.enabled ? RestClient.builder().baseUrl(baseUrl).build() : null;
    }

    /**
     * 通知节点离线（逐节点、失败忽略）。
     *
     * @param nodeIds 离线节点 ID 列表
     */
    public void notifyOffline(List<String> nodeIds) {
        if (!enabled || nodeIds == null || nodeIds.isEmpty()) {
            return;
        }
        for (String nodeId : nodeIds) {
            try {
                client.post().uri("/internal/training-jobs/node-offline")
                        .header("X-Internal-Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("nodeId", nodeId))
                        .retrieve()
                        .toBodilessEntity();
                log.info("[NODE OFFLINE] notified training nodeId={}", nodeId);
            } catch (Exception ex) {  // noqa: BLE001 - 通知失败不阻断离线处理
                log.warn("[NODE OFFLINE] notify training failed nodeId={}: {}", nodeId, ex.getMessage());
            }
        }
    }
}
