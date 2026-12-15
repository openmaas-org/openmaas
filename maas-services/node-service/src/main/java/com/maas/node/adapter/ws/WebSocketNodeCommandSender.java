/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.node.domain.port.NodeCommandPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.UUID;

/**
 * 基于 WebSocket 的节点指令发送器。
 *
 * <p>分层：adapter/ws。节点离线时返回 false（由上层标记 timeout/failed）。</p>
 */
@Component
public class WebSocketNodeCommandSender implements NodeCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketNodeCommandSender.class);

    private final NodeSessionRegistry registry;
    private final ObjectMapper objectMapper;

    public WebSocketNodeCommandSender(NodeSessionRegistry registry, ObjectMapper objectMapper) {
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean send(long tenantId, String nodeId, WsPayloads.NodeCmd payload) {
        WebSocketSession session = registry.find(nodeId).orElse(null);
        if (session == null || !session.isOpen()) {
            log.warn("[NODE CMD] node offline nodeId={} commandId={}", nodeId, payload.commandId());
            return false;
        }
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("type", WsMessageType.NODE_CMD.name());
            node.put("msgId", UUID.randomUUID().toString());
            node.put("runtimeType", "node-agent");
            node.put("nodeId", nodeId);
            node.put("tenantId", tenantId);
            node.put("timestamp", System.currentTimeMillis());
            node.set("payload", objectMapper.valueToTree(payload));
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(node)));
            log.info("[NODE CMD] sent nodeId={} command={} commandId={}",
                    nodeId, payload.command(), payload.commandId());
            return true;
        } catch (Exception ex) {
            log.error("[NODE CMD] send failed nodeId={} commandId={}", nodeId, payload.commandId(), ex);
            return false;
        }
    }
}
