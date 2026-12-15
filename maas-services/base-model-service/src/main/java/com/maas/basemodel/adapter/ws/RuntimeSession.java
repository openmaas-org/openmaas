/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws;

import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;

/**
 * 对 {@link WebSocketSession} 的轻量包装。
 *
 * <p>分层：adapter/ws。承载节点身份、鉴权状态与心跳时间；发送加锁保证线程安全
 * （WebSocketSession 本身非线程安全）。</p>
 */
public class RuntimeSession {

    private final WebSocketSession session;
    private final long connectedAt = System.currentTimeMillis();

    private volatile String nodeId;
    private volatile WsRuntimeType runtimeType;
    private volatile long tenantId;
    private volatile boolean authenticated;
    private volatile long lastHeartbeatAt = System.currentTimeMillis();
    private volatile Boolean sandboxCapable;
    private volatile java.util.Map<String, String> toolVersions = java.util.Map.of();
    private volatile java.util.List<String> runningTaskIds = java.util.List.of();

    public RuntimeSession(WebSocketSession session) {
        this.session = session;
    }

    /** 绑定节点身份（AUTH/NODE_REGISTER 上报）。 */
    public void bind(String nodeId, WsRuntimeType runtimeType, long tenantId) {
        this.nodeId = nodeId;
        this.runtimeType = runtimeType;
        this.tenantId = tenantId;
    }

    /** 刷新心跳时间。 */
    public void touch() {
        this.lastHeartbeatAt = System.currentTimeMillis();
    }

    /** 线程安全发送文本帧。 */
    public synchronized void send(String json) {
        try {
            if (session.isOpen()) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException ex) {
            // 发送失败视为连接已坏，交由关闭回调清理；此处仅抛运行时异常供上层记录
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

    /** 是否已鉴权。 */
    public boolean isAuthenticated() {
        return authenticated;
    }

    public void markAuthenticated() {
        this.authenticated = true;
    }

    /** AUTH 超时判定。 */
    public boolean isAuthExpired(long now, int timeoutSeconds) {
        return !authenticated && now - connectedAt > timeoutSeconds * 1000L;
    }

    /** 心跳超时判定。 */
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

    public Boolean getSandboxCapable() {
        return sandboxCapable;
    }

    public void setSandboxCapable(Boolean sandboxCapable) {
        this.sandboxCapable = sandboxCapable;
    }

    public java.util.Map<String, String> getToolVersions() {
        return toolVersions;
    }

    public void setToolVersions(java.util.Map<String, String> toolVersions) {
        this.toolVersions = toolVersions == null ? java.util.Map.of() : toolVersions;
    }

    /** 在途任务 ID 列表（来自 NODE_REGISTER / NODE_STATUS）。 */
    public java.util.List<String> getRunningTaskIds() {
        return runningTaskIds;
    }

    public void setRunningTaskIds(java.util.List<String> runningTaskIds) {
        this.runningTaskIds = runningTaskIds == null ? java.util.List.of() : java.util.List.copyOf(runningTaskIds);
    }

    /** 在途任务数。 */
    public int activeTaskCount() {
        return runningTaskIds.size();
    }
}
