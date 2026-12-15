/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 已连接 image-builder 会话注册表（按 nodeId）。 */
@Component
public class BuilderSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(BuilderSessionRegistry.class);

    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    /**
     * 注册 builder。
     *
     * @param nodeId  节点 ID
     * @param session 会话
     */
    public void register(String nodeId, WebSocketSession session) {
        sessions.put(nodeId, session);
        log.info("[IMAGE WS] builder registered nodeId={} total={}", nodeId, sessions.size());
    }

    /**
     * 移除会话。
     *
     * @param session 会话
     */
    public void remove(WebSocketSession session) {
        sessions.entrySet().removeIf(e -> e.getValue().getId().equals(session.getId()));
    }

    /**
     * 是否在线。
     *
     * @param nodeId 节点 ID
     * @return 在线
     */
    public boolean online(String nodeId) {
        WebSocketSession s = sessions.get(nodeId);
        return s != null && s.isOpen();
    }

    /** 任取一个在线 builder（可空）。 */
    public String anyOnline() {
        return sessions.entrySet().stream().filter(e -> e.getValue().isOpen())
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /**
     * 发送文本消息。
     *
     * @param nodeId  节点
     * @param payload JSON
     * @return 是否成功
     */
    /** 在线构建器节点 ID 列表（快照）。 */
    public java.util.List<String> onlineNodes() {
        return new java.util.ArrayList<>(sessions.keySet());
    }

    public boolean send(String nodeId, String payload) {
        WebSocketSession s = sessions.get(nodeId);
        if (s == null || !s.isOpen()) {
            return false;
        }
        try {
            s.sendMessage(new TextMessage(payload));
            return true;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE WS] send failed nodeId={}: {}", nodeId, ex.getMessage());
            return false;
        }
    }
}
