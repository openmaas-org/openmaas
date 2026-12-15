/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.ws;

import com.maas.dataset.adapter.ws.config.RuntimeWsProperties;
import com.maas.dataset.app.service.DatasetImportAppService;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行时 WS 端点（hub-lite）。
 *
 * <p>分层：adapter/ws。职责：连接生命周期、首帧 AUTH 鉴权、心跳刷新、交由
 * {@link RuntimeMessageRouter} 分发业务消息。路径 {@code /ws/dataset}。</p>
 */
@Component
public class RuntimeWebSocketEndpoint extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(RuntimeWebSocketEndpoint.class);

    private final WsEnvelopeCodec codec;
    private final RuntimeSessionRegistry registry;
    private final RuntimeMessageRouter router;
    private final RuntimeWsProperties properties;
    private final DatasetImportAppService importService;

    /** sessionId → 会话（含未鉴权连接，便于 AUTH 超时清理）。 */
    private final Map<String, RuntimeSession> sessions = new ConcurrentHashMap<>();

    public RuntimeWebSocketEndpoint(WsEnvelopeCodec codec, RuntimeSessionRegistry registry,
                                    RuntimeMessageRouter router, RuntimeWsProperties properties,
                                    DatasetImportAppService importService) {
        this.codec = codec;
        this.registry = registry;
        this.router = router;
        this.properties = properties;
        this.importService = importService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.put(session.getId(), new RuntimeSession(session));
        log.info("ws connected: {}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        RuntimeSession rs = sessions.get(session.getId());
        if (rs == null) {
            return;
        }
        WsEnvelope envelope;
        try {
            envelope = codec.decode(message.getPayload());
        } catch (Exception ex) {
            log.warn("invalid ws frame, closing: {}", ex.getMessage());
            rs.close(CloseStatus.BAD_DATA);
            return;
        }
        if (envelope.type() == WsMessageType.AUTH) {
            handleAuth(rs, envelope);
            return;
        }
        if (!rs.isAuthenticated()) {
            log.warn("unauthenticated session {} sent {}", session.getId(), envelope.type());
            rs.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        if (envelope.type() == WsMessageType.PING) {
            rs.touch();
            sendPong(rs, envelope);
            return;
        }
        rs.touch();
        router.route(rs, envelope);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        RuntimeSession rs = sessions.remove(session.getId());
        if (rs != null) {
            registry.unregister(rs);
            log.info("ws closed: node={} status={}", rs.getNodeId(), status);
            // 节点断开：把该租户在途 running 任务置 failed（可用断点重新拉取）
            if (rs.isAuthenticated()) {
                TenantContext.set(rs.getTenantId());
                try {
                    importService.failRunningTasks(
                            "dataset-importer node disconnected: " + rs.getNodeId());
                } finally {
                    TenantContext.clear();
                }
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("ws transport error on {}: {}", session.getId(), exception.getMessage());
    }

    /** 全部会话快照（供心跳/鉴权超时巡检）。 */
    public Collection<RuntimeSession> sessions() {
        return sessions.values();
    }

    /** 首帧鉴权：校验静态 token 并回 AUTH_ACK。 */
    private void handleAuth(RuntimeSession rs, WsEnvelope envelope) {
        rs.bind(envelope.nodeId(), envelope.runtimeType(), envelope.tenantId());
        String token = envelope.payload() == null ? null : envelope.payload().path("token").asText(null);
        boolean ok = properties.getAuthToken() != null && properties.getAuthToken().equals(token);
        WsPayloads.AuthAck ack = new WsPayloads.AuthAck(ok, System.currentTimeMillis(),
                properties.getHeartbeatIntervalSeconds(), ok ? null : "invalid token");
        rs.send(encode(codec.build(WsMessageType.AUTH_ACK, envelope.runtimeType(), envelope.nodeId(),
                envelope.tenantId(), null, envelope.traceId(), ack)));
        log.debug("[WS SEND] messageType=AUTH_ACK nodeId={} ok={}", envelope.nodeId(), ok);
        if (ok) {
            rs.markAuthenticated();
            log.info("ws authenticated: node={} type={}", envelope.nodeId(), envelope.runtimeType());
        } else {
            log.warn("ws auth failed: node={}", envelope.nodeId());
            rs.close(new CloseStatus(4001, "AUTH_FAILED"));
        }
    }

    /** 回复 PONG。 */
    private void sendPong(RuntimeSession rs, WsEnvelope envelope) {
        rs.send(encode(codec.build(WsMessageType.PONG, envelope.runtimeType(), envelope.nodeId(),
                envelope.tenantId(), null, envelope.traceId(), null)));
        log.debug("[WS SEND] messageType=PONG nodeId={}", envelope.nodeId());
    }

    /** 统一处理发送期异常，避免单帧失败影响主循环。 */
    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
