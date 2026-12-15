/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.ws;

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
 * <p>分层：adapter/ws。以 nodeId 为键；重复连接踢旧连新（4004）。</p>
 */
@Component
public class RuntimeSessionRegistry {

    private final Map<String, RuntimeSession> byNodeId = new ConcurrentHashMap<>();

    /** 注册；同 nodeId 踢旧。 */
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

    /** 注销（仅当仍是当前对象）。 */
    public void unregister(RuntimeSession session) {
        if (session.getNodeId() != null) {
            byNodeId.remove(session.getNodeId(), session);
        }
    }

    /**
     * 查找指定租户在线的训练节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findTrainer(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.MODEL_TRAINER
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated())
                .findFirst();
    }

    /**
     * 按 nodeId 查找指定类型的在线会话（用于把控制指令精准投递到任务所在节点）。
     *
     * @param nodeId     节点 ID
     * @param type       运行时类型
     * @param tenantId   租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findByNodeId(String nodeId, WsRuntimeType type, long tenantId) {
        if (nodeId == null || nodeId.isBlank()) {
            return Optional.empty();
        }
        RuntimeSession session = byNodeId.get(nodeId);
        if (session == null || session.getRuntimeType() != type
                || session.getTenantId() != tenantId || !session.isAuthenticated()) {
            return Optional.empty();
        }
        return Optional.of(session);
    }

    /** 全部会话快照。 */
    public List<RuntimeSession> all() {
        return List.copyOf(byNodeId.values());
    }
}
