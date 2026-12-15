/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.scheduler.app.service.GpuIngestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GPU 上报 WS 端点（{@code /ws/gpu}）：摄入 GPU_REGISTER/GPU_REPORT/NODE_STATUS.tasks。
 *
 * <p>分层：adapter/ws。鉴权：首帧 AUTH（bootstrap token），随后接收上报。</p>
 */
@Component
public class GpuWebSocketEndpoint extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(GpuWebSocketEndpoint.class);

    private final GpuIngestService ingestService;
    private final ObjectMapper objectMapper;
    private final String bootstrapToken;
    private final int reportIntervalSeconds;
    private final Map<String, Boolean> authenticated = new ConcurrentHashMap<>();
    private final Map<String, WebSocketSession> sessionsByNode = new ConcurrentHashMap<>();

    public GpuWebSocketEndpoint(GpuIngestService ingestService, ObjectMapper objectMapper,
                                @Value("${maas.gpu.bootstrap-token:dev-bootstrap-token}")
                                String bootstrapToken,
                                @Value("${maas.gpu.report-interval-seconds:15}")
                                int reportIntervalSeconds) {
        this.ingestService = ingestService;
        this.objectMapper = objectMapper;
        this.bootstrapToken = bootstrapToken;
        this.reportIntervalSeconds = reportIntervalSeconds;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        authenticated.put(session.getId(), false);
        log.debug("[GPU WS] connected session={}", session.getId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        authenticated.remove(session.getId());
        sessionsByNode.values().removeIf(s -> s.getId().equals(session.getId()));
        log.debug("[GPU WS] closed session={} status={}", session.getId(), status);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        WsEnvelope envelope;
        try {
            envelope = objectMapper.readValue(message.getPayload(), WsEnvelope.class);
        } catch (Exception ex) {
            log.warn("[GPU WS] invalid message dropped: {}", ex.getMessage());
            return;
        }
        try {
            if (envelope.type() == WsMessageType.AUTH) {
                onAuth(session, envelope);
                return;
            }
            if (!Boolean.TRUE.equals(authenticated.get(session.getId()))) {
                log.warn("[GPU WS] unauthenticated message dropped type={}", envelope.type());
                return;
            }
            TenantContext.set(envelope.tenantId());
            dispatch(session, envelope);
        } catch (Exception ex) {
            log.error("[GPU WS] handle {} failed", envelope.type(), ex);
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
        authenticated.put(session.getId(), true);
        sessionsByNode.put(envelope.nodeId(), session);
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("ok", true);
        payload.put("serverTime", System.currentTimeMillis());
        payload.put("heartbeatIntervalSeconds", reportIntervalSeconds);
        session.sendMessage(new TextMessage(envelope(WsMessageType.AUTH_ACK, envelope, payload)));
        log.info("[GPU WS] auth ok nodeId={} runtimeType={}", envelope.nodeId(), envelope.runtimeType());
    }

    private void dispatch(WebSocketSession session, WsEnvelope envelope) throws Exception {
        JsonNode payload = envelope.payload();
        switch (envelope.type()) {
            case GPU_REGISTER -> {
                WsPayloads.GpuRegister register =
                        objectMapper.treeToValue(payload, WsPayloads.GpuRegister.class);
                ingestService.onRegister(envelope.nodeId(), register);
            }
            case GPU_REPORT -> {
                WsPayloads.GpuReport report =
                        objectMapper.treeToValue(payload, WsPayloads.GpuReport.class);
                ingestService.onReport(envelope.nodeId(), report);
                if (report.seq() != null && session.isOpen()) {
                    ObjectNode ack = objectMapper.createObjectNode();
                    ack.put("seq", report.seq());
                    session.sendMessage(new TextMessage(envelope(WsMessageType.GPU_REPORT_ACK, envelope, ack)));
                }
            }
            case NODE_STATUS -> {
                WsPayloads.NodeStatus status =
                        objectMapper.treeToValue(payload, WsPayloads.NodeStatus.class);
                ingestService.onNodeStatus(envelope.nodeId(), envelope.runtimeType().wireName(),
                        status.tasks() == null ? java.util.List.of() : status.tasks());
            }
            case GPU_KILL_RESULT -> {
                WsPayloads.GpuKillResult r = objectMapper.treeToValue(payload, WsPayloads.GpuKillResult.class);
                log.info("[GPU WS] kill result node={} ok={} msg={}", envelope.nodeId(), r.ok(), r.message());
            }
            default -> log.debug("[GPU WS] ignored type={}", envelope.type());
        }
    }

    /** 向节点下发进程终止命令；节点不在线返回 false。 */
    public boolean sendKillProcess(String nodeId, int deviceIndex, List<Long> pids, String signal) {
        WebSocketSession session = sessionsByNode.get(nodeId);
        if (session == null || !session.isOpen()) {
            return false;
        }
        try {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("commandId", UUID.randomUUID().toString());
            payload.put("deviceIndex", deviceIndex);
            payload.putArray("pids").addAll(pids.stream().map(p -> objectMapper.getNodeFactory().numberNode(p)).toList());
            payload.put("signal", signal == null || signal.isBlank() ? "TERM" : signal);
            ObjectNode env = objectMapper.createObjectNode();
            env.put("type", WsMessageType.GPU_KILL_PROCESS.name());
            env.put("msgId", UUID.randomUUID().toString());
            env.put("runtimeType", WsRuntimeType.GPU_AGENT.wireName());
            env.put("nodeId", nodeId);
            env.put("tenantId", 0L);
            env.put("timestamp", System.currentTimeMillis());
            env.set("payload", payload);
            session.sendMessage(new TextMessage(objectMapper.writeValueAsString(env)));
            return true;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU WS] send kill failed node={}: {}", nodeId, ex.getMessage());
            return false;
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
