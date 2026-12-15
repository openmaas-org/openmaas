/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;

/**
 * 对 {@link WebSocketSession} 的轻量包装。
 *
 * <p>分层：adapter/ws。</p>
 */
public class RuntimeSession {

    private final WebSocketSession session;
    private final long connectedAt = System.currentTimeMillis();

    private volatile String nodeId;
    /** worker 进程启动标识；每次进程启动不同，用于恢复对账与旧结果隔离。 */
    private volatile String bootId;
    private volatile WsRuntimeType runtimeType;
    private volatile long tenantId;
    private volatile WsPayloads.RuntimeCapabilities runtimeCapabilities;
    private volatile boolean authenticated;
    private volatile long lastHeartbeatAt = System.currentTimeMillis();

    public RuntimeSession(WebSocketSession session) {
        this.session = session;
    }

    public void bind(String nodeId, WsRuntimeType runtimeType, long tenantId) {
        this.nodeId = nodeId;
        this.runtimeType = runtimeType;
        this.tenantId = tenantId;
    }

    public void touch() {
        this.lastHeartbeatAt = System.currentTimeMillis();
    }

    public synchronized void send(String json) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("failed to send ws message to " + nodeId, ex);
        }
    }

    public synchronized void close(CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            // ignore
        }
        this.authenticated = false;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    public void markAuthenticated() {
        this.authenticated = true;
    }

    public boolean isAuthExpired(long now, int timeoutSeconds) {
        return !authenticated && now - connectedAt > timeoutSeconds * 1000L;
    }

    public boolean isHeartbeatExpired(long now, int timeoutSeconds) {
        return now - lastHeartbeatAt > timeoutSeconds * 1000L;
    }

    public String getSessionId() {
        return session.getId();
    }

    public String getNodeId() {
        return nodeId;
    }

    public String getBootId() {
        return bootId;
    }

    public void setBootId(String bootId) {
        this.bootId = bootId;
    }

    public WsRuntimeType getRuntimeType() {
        return runtimeType;
    }

    public long getTenantId() {
        return tenantId;
    }

    public WsPayloads.RuntimeCapabilities getRuntimeCapabilities() {
        return runtimeCapabilities;
    }

    public void setRuntimeCapabilities(WsPayloads.RuntimeCapabilities runtimeCapabilities) {
        this.runtimeCapabilities = runtimeCapabilities;
    }

    public long getConnectedAt() {
        return connectedAt;
    }

    public long getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }
}
