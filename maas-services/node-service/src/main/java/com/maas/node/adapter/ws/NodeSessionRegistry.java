/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.ws;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * 节点代理在线会话注册表（nodeId → WebSocketSession）。
 *
 * <p>分层：adapter/ws。供服务端主动下发 NODE_CMD。</p>
 */
@Component
public class NodeSessionRegistry {

    private final Map<String, WebSocketSession> byNode = new ConcurrentHashMap<>();
    private final Map<String, String> sessionToNode = new ConcurrentHashMap<>();

    /** 注册会话。 */
    public void register(String nodeId, WebSocketSession session) {
        byNode.put(nodeId, session);
        sessionToNode.put(session.getId(), nodeId);
    }

    /** 按会话注销。 */
    public void unregister(WebSocketSession session) {
        String nodeId = sessionToNode.remove(session.getId());
        if (nodeId != null) {
            byNode.remove(nodeId, session);
        }
    }

    /** 是否在线。 */
    public boolean isOnline(String nodeId) {
        WebSocketSession session = byNode.get(nodeId);
        return session != null && session.isOpen();
    }

    /** 关闭并注销会话（禁用/移除时）。 */
    public void close(String nodeId) {
        WebSocketSession session = byNode.remove(nodeId);
        if (session != null) {
            sessionToNode.remove(session.getId());
            try {
                session.close();
            } catch (Exception ignored) {
                // 忽略关闭异常
            }
        }
    }

    /** 取会话。 */
    public Optional<WebSocketSession> find(String nodeId) {
        return Optional.ofNullable(byNode.get(nodeId));
    }
}
