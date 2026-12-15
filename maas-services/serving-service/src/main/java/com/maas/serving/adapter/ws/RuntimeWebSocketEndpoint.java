/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.adapter.ws.config.RuntimeWsProperties;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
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
 * 运行时 WS 端点（路径 {@code /ws/serving}）。
 *
 * <p>分层：adapter/ws。连接生命周期、首帧 AUTH、心跳，业务消息转 {@link RuntimeMessageRouter}。</p>
 */
@Component
public class RuntimeWebSocketEndpoint extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(RuntimeWebSocketEndpoint.class);

    private final WsEnvelopeCodec codec;
    private final RuntimeSessionRegistry registry;
    private final RuntimeMessageRouter router;
    private final RuntimeWsProperties properties;
    private final ImageGenWorkerCatalog imageGenWorkerCatalog;

    private final Map<String, RuntimeSession> sessions = new ConcurrentHashMap<>();

    public RuntimeWebSocketEndpoint(WsEnvelopeCodec codec, RuntimeSessionRegistry registry,
                                    RuntimeMessageRouter router, RuntimeWsProperties properties,
                                    ImageGenWorkerCatalog imageGenWorkerCatalog) {
        this.codec = codec;
        this.registry = registry;
        this.router = router;
        this.properties = properties;
        this.imageGenWorkerCatalog = imageGenWorkerCatalog;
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
            imageGenWorkerCatalog.release(rs.getNodeId());
            log.info("ws closed: node={} status={}", rs.getNodeId(), status);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("ws transport error on {}: {}", session.getId(), exception.getMessage());
    }

    /** 全部会话快照。 */
    public Collection<RuntimeSession> sessions() {
        return sessions.values();
    }

    private void handleAuth(RuntimeSession rs, WsEnvelope envelope) {
        rs.bind(envelope.nodeId(), envelope.runtimeType(), envelope.tenantId());
        String token = envelope.payload() == null ? null : envelope.payload().path("token").asText(null);
        boolean ok = properties.getAuthToken() != null && properties.getAuthToken().equals(token);
        WsPayloads.AuthAck ack = new WsPayloads.AuthAck(ok, System.currentTimeMillis(),
                properties.getHeartbeatIntervalSeconds(), ok ? null : "invalid token");
        rs.send(encode(codec.build(WsMessageType.AUTH_ACK, envelope.runtimeType(), envelope.nodeId(),
                envelope.tenantId(), null, envelope.traceId(), ack)));
        if (ok) {
            rs.markAuthenticated();
            log.info("ws authenticated: node={} type={}", envelope.nodeId(), envelope.runtimeType());
        } else {
            rs.close(new CloseStatus(4001, "AUTH_FAILED"));
        }
    }

    private void sendPong(RuntimeSession rs, WsEnvelope envelope) {
        rs.send(encode(codec.build(WsMessageType.PONG, envelope.runtimeType(), envelope.nodeId(),
                envelope.tenantId(), null, envelope.traceId(), null)));
    }

    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
