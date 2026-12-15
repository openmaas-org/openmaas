/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.node.app.service.NodeCommandService;
import com.maas.node.app.service.NodeComponentService;
import com.maas.node.app.service.NodeRegistryService;
import com.maas.node.app.support.NodeWsMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 节点代理 WS 端点（{@code /ws/node-agent}）：AUTH + 注册 + 心跳。
 *
 * <p>分层：adapter/ws。鉴权：首帧 AUTH（bootstrap token），随后接收上行消息。</p>
 */
@Component
public class NodeAgentWebSocketEndpoint extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(NodeAgentWebSocketEndpoint.class);

    private final NodeRegistryService registryService;
    private final NodeComponentService componentService;
    private final NodeCommandService commandService;
    private final NodeSessionRegistry sessionRegistry;
    private final ObjectMapper objectMapper;
    private final NodeWsMetrics metrics;
    private final String bootstrapToken;
    private final int heartbeatIntervalSeconds;
    private final Map<String, Boolean> authenticated = new ConcurrentHashMap<>();

    public NodeAgentWebSocketEndpoint(NodeRegistryService registryService,
                                      NodeComponentService componentService,
                                      NodeCommandService commandService,
                                      NodeSessionRegistry sessionRegistry,
                                      ObjectMapper objectMapper,
                                      NodeWsMetrics metrics,
                                      @Value("${maas.node.bootstrap-token:dev-bootstrap-token}")
                                      String bootstrapToken,
                                      @Value("${maas.node.heartbeat-interval-seconds:10}")
                                      int heartbeatIntervalSeconds) {
        this.registryService = registryService;
        this.componentService = componentService;
        this.commandService = commandService;
        this.sessionRegistry = sessionRegistry;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
        this.bootstrapToken = bootstrapToken;
        this.heartbeatIntervalSeconds = heartbeatIntervalSeconds;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        authenticated.put(session.getId(), false);
        log.debug("[NODE WS] connected session={}", session.getId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        authenticated.remove(session.getId());
        sessionRegistry.unregister(session);
        log.debug("[NODE WS] closed session={} status={}", session.getId(), status);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        WsEnvelope envelope;
        try {
            envelope = objectMapper.readValue(message.getPayload(), WsEnvelope.class);
        } catch (Exception ex) {
            log.warn("[NODE WS] invalid message dropped: {}", ex.getMessage());
            metrics.invalid();
            return;
        }
        try {
            if (envelope.type() == WsMessageType.AUTH) {
                onAuth(session, envelope);
                return;
            }
            if (!Boolean.TRUE.equals(authenticated.get(session.getId()))) {
                log.warn("[NODE WS] unauthenticated message dropped type={}", envelope.type());
                return;
            }
            TenantContext.set(envelope.tenantId());
            dispatch(envelope);
        } catch (Exception ex) {
            log.error("[NODE WS] handle {} failed", envelope.type(), ex);
            metrics.invalid();
        } finally {
            TenantContext.clear();
        }
    }

    private void onAuth(WebSocketSession session, WsEnvelope envelope) throws Exception {
        JsonNode token = envelope.payload() == null ? null : envelope.payload().path("token");
        boolean ok = token != null && bootstrapToken.equals(token.asText());
        if (!ok) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        if (registryService.isBlocked(envelope.nodeId())) {
            ObjectNode deny = objectMapper.createObjectNode();
            deny.put("ok", false);
            deny.put("reason", "node disabled or decommissioned");
            session.sendMessage(new TextMessage(envelope(WsMessageType.AUTH_ACK, envelope, deny)));
            session.close(CloseStatus.POLICY_VIOLATION);
            log.warn("[NODE WS] rejected blocked nodeId={}", envelope.nodeId());
            return;
        }
        authenticated.put(session.getId(), true);
        sessionRegistry.register(envelope.nodeId(), session);
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("ok", true);
        payload.put("serverTime", System.currentTimeMillis());
        payload.put("heartbeatIntervalSeconds", heartbeatIntervalSeconds);
        // 协议版本与已识别运行时类型：供 agent 侧降级/告警（未知角色不再致命）
        payload.put("protocolVersion", 1);
        var types = payload.putArray("supportedRuntimeTypes");
        Arrays.stream(WsRuntimeType.values()).map(WsRuntimeType::wireName).forEach(types::add);
        session.sendMessage(new TextMessage(envelope(WsMessageType.AUTH_ACK, envelope, payload)));
        log.info("[NODE WS] auth ok nodeId={}", envelope.nodeId());
    }

    private void dispatch(WsEnvelope envelope) throws Exception {
        JsonNode payload = envelope.payload();
        switch (envelope.type()) {
            case NODE_AGENT_REGISTER -> {
                WsPayloads.NodeAgentRegister register =
                        objectMapper.treeToValue(payload, WsPayloads.NodeAgentRegister.class);
                registryService.register(envelope.nodeId(), envelope.tenantId(), register);
            }
            case NODE_AGENT_HEARTBEAT -> {
                WsPayloads.NodeAgentHeartbeat heartbeat =
                        objectMapper.treeToValue(payload, WsPayloads.NodeAgentHeartbeat.class);
                registryService.heartbeat(envelope.nodeId(), heartbeat);
            }
            case COMPONENT_STATUS -> {
                WsPayloads.ComponentStatus status =
                        objectMapper.treeToValue(payload, WsPayloads.ComponentStatus.class);
                componentService.updateFromStatus(status);
            }
            case NODE_CMD_ACK -> {
                WsPayloads.NodeCmdAck ack =
                        objectMapper.treeToValue(payload, WsPayloads.NodeCmdAck.class);
                commandService.onAck(ack);
            }
            case NODE_CMD_RESULT -> {
                WsPayloads.NodeCmdResult result =
                        objectMapper.treeToValue(payload, WsPayloads.NodeCmdResult.class);
                commandService.onResult(result);
            }
            default -> log.debug("[NODE WS] ignored type={}", envelope.type());
        }
    }

    /** 构造下行信封 JSON。 */
    private String envelope(WsMessageType type, WsEnvelope req, ObjectNode payload) throws Exception {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", type.name());
        node.put("msgId", UUID.randomUUID().toString());
        node.put("runtimeType", req.runtimeType().wireName());
        node.put("nodeId", req.nodeId());
        node.put("tenantId", req.tenantId());
        node.put("timestamp", System.currentTimeMillis());
        node.set("payload", payload);
        return objectMapper.writeValueAsString(node);
    }
}
