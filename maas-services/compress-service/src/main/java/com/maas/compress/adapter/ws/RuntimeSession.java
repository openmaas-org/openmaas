/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.List;

/**
 * 对 {@link WebSocketSession} 的轻量包装。
 *
 * <p>分层：adapter/ws。发送加锁保证线程安全。</p>
 */
public class RuntimeSession {

    private final WebSocketSession session;
    private final long connectedAt = System.currentTimeMillis();

    private volatile String nodeId;
    private volatile WsRuntimeType runtimeType;
    private volatile long tenantId;
    private volatile boolean authenticated;
    private volatile List<String> backends = List.of();
    private volatile long lastHeartbeatAt = System.currentTimeMillis();

    public RuntimeSession(WebSocketSession session) {
        this.session = session;
    }

    /** 绑定节点身份。 */
    public void bind(String nodeId, WsRuntimeType runtimeType, long tenantId) {
        this.nodeId = nodeId;
        this.runtimeType = runtimeType;
        this.tenantId = tenantId;
    }

    /** 设置可承接的压缩方法。 */
    public void setBackends(List<String> values) {
        this.backends = values == null ? List.of() : List.copyOf(values);
    }

    /** 是否支持指定压缩方法；未上报能力时兼容所有方法。 */
    public boolean supports(String method) {
        if (method == null || method.isBlank() || backends.isEmpty()) {
            return true;
        }
        return backends.stream().anyMatch(value -> value.equalsIgnoreCase(method));
    }

    /** 可承接的压缩方法。 */
    public List<String> getBackends() {
        return List.copyOf(backends);
    }

    /** 刷新心跳。 */
    public void touch() {
        this.lastHeartbeatAt = System.currentTimeMillis();
    }

    /** 线程安全发送。 */
    public synchronized void send(String json) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("failed to send ws message to " + nodeId, ex);
        }
    }

    /** 关闭连接。 */
    public synchronized void close(CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            // 关闭失败无需处理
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

    public WsRuntimeType getRuntimeType() {
        return runtimeType;
    }

    public long getTenantId() {
        return tenantId;
    }

    public long getConnectedAt() {
        return connectedAt;
    }

    public long getLastHeartbeatAt() {
        return lastHeartbeatAt;
    }
}
