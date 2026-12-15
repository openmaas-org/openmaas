/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.ws;

import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行时连接注册表（M0 单副本内存实现）。
 *
 * <p>分层：adapter/ws。以 nodeId 为键；重复连接踢旧连新（4004）。
 * M1 迁移到 Redis ConnectionRegistry + Pub/Sub，本接口保持不变。</p>
 */
@Component
public class RuntimeSessionRegistry {

    /** nodeId → 会话。 */
    private final Map<String, RuntimeSession> byNodeId = new ConcurrentHashMap<>();

    /**
     * 注册会话；同 nodeId 已存在时踢掉旧连接。
     *
     * @param session 已绑定身份的会话
     */
    public void register(RuntimeSession session) {
        String nodeId = session.getNodeId();
        if (nodeId == null) {
            return;
        }
        RuntimeSession old = byNodeId.put(nodeId, session);
        if (old != null && old != session) {
            old.close(new CloseStatus(4004, "NODE_ALREADY_CONNECTED"));
        }
    }

    /**
     * 注销会话（仅当仍是当前注册对象时移除，避免误删新连接）。
     *
     * @param session 会话
     */
    public void unregister(RuntimeSession session) {
        if (session.getNodeId() != null) {
            byNodeId.remove(session.getNodeId(), session);
        }
    }

    /**
     * 查找指定租户在线的拉取节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findImporter(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_IMPORTER
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated())
                .findFirst();
    }

    /**
     * 查找指定租户在线的数据集扫描节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findScanner(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_SCANNER
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated())
                .findFirst();
    }

    /**
     * 查找指定租户在线的数据集派生处理节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findTransformer(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_TRANSFORMER
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated())
                .findFirst();
    }

    /**
     * 查找指定租户在线的数据集检索索引节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findIndexer(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_INDEXER
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated())
                .findFirst();
    }

    /** 全部已注册会话快照。 */
    public List<RuntimeSession> all() {
        return List.copyOf(byNodeId.values());
    }
}
