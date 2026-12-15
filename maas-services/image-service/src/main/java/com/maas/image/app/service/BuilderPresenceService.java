/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 构建器在线探测：记录 WS/HTTP 心跳，判断在线。
 *
 * <p>WS 通道 REGISTER/HEARTBEAT 与 HTTP 轮询（builds/scans next）都会刷新心跳。</p>
 */
@Service
public class BuilderPresenceService {

    private final long onlineWindowSeconds;
    private final Map<String, Presence> presences = new ConcurrentHashMap<>();

    public BuilderPresenceService(@Value("${maas.image.builder.online-window-seconds:30}") long onlineWindowSeconds) {
        this.onlineWindowSeconds = Math.max(5, onlineWindowSeconds);
    }

    /**
     * 刷新心跳。
     *
     * @param nodeId 节点 ID
     * @param mode   连接方式（ws/http）
     */
    public void touch(String nodeId, String mode) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        presences.put(nodeId, new Presence(nodeId, mode, OffsetDateTime.now()));
    }

    /** 列表（含在线判定）。 */
    public List<Status> list() {
        OffsetDateTime threshold = OffsetDateTime.now().minusSeconds(onlineWindowSeconds);
        return presences.values().stream()
                .map(p -> new Status(p.nodeId(), p.mode(), p.lastSeen().isAfter(threshold), p.lastSeen()))
                .sorted(Comparator.comparing(Status::online).reversed()
                        .thenComparing(Status::lastSeen, Comparator.reverseOrder()))
                .toList();
    }

    private record Presence(String nodeId, String mode, OffsetDateTime lastSeen) {
    }

    /**
     * 构建器状态。
     *
     * @param nodeId   节点 ID
     * @param mode     连接方式
     * @param online   是否在线
     * @param lastSeen 最后心跳
     */
    public record Status(String nodeId, String mode, boolean online, OffsetDateTime lastSeen) {
    }
}
