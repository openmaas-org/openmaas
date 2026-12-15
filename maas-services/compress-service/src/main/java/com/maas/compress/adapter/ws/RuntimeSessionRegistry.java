/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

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
     * 查找指定租户在线的压缩节点。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findCompressor(long tenantId) {
        return findCompressor(tenantId, null);
    }

    /** 按租户与压缩方法查找在线节点。 */
    public Optional<RuntimeSession> findCompressor(long tenantId, String method) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.MODEL_COMPRESSOR
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated()
                        && s.supports(method))
                .findFirst();
    }

    /** 全部指定租户在线压缩节点。 */
    public List<RuntimeSession> findCompressors(long tenantId) {
        return byNodeId.values().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.MODEL_COMPRESSOR
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated()).toList();
    }

    /** 全部会话快照。 */
    public List<RuntimeSession> all() {
        return List.copyOf(byNodeId.values());
    }
}
