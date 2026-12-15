/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行时连接注册表（M0 单副本内存实现）。
 *
 * <p>分层：adapter/ws。</p>
 */
@Component
public class RuntimeSessionRegistry {

    private final Map<String, RuntimeSession> byNodeId = new ConcurrentHashMap<>();

    /** 注册；同 nodeId 踢旧。 */
    public void register(RuntimeSession session) {
        String nodeId = session.getNodeId();
        if (nodeId == null) {
            return;
        }
        RuntimeSession old = byNodeId.put(nodeId, session);
        if (old != null && old != session) {
            old.close(new CloseStatus(4004, "NODE_ALREADY_CONNECTED"));
        }
    }

    /** 注销。 */
    public void unregister(RuntimeSession session) {
        if (session.getNodeId() != null) {
            byNodeId.remove(session.getNodeId(), session);
        }
    }

    /**
     * 查找在线 inference worker。
     *
     * @param tenantId 租户 ID
     * @return 会话，可空
     */
    public Optional<RuntimeSession> findServer(long tenantId) {
        return findServer(tenantId, "");
    }

    /**
     * 查找在线推理运行时（优先指定节点；否则优先 inference-worker 节点）。
     *
     * @param tenantId       租户
     * @param preferredNode 目标节点，可空
     * @return 会话
     */
    public Optional<RuntimeSession> findServer(long tenantId, String preferredNode) {
        return findServer(tenantId, preferredNode, null);
    }

    /**
     * 查找支持指定引擎的在线推理运行时。
     *
     * <p>非 ollama 引擎不会回退到旧 Ollama 节点；无兼容节点时返回空。</p>
     *
     * @param tenantId      租户
     * @param preferredNode 首选节点，可空
     * @param engine        引擎（vllm/transformers/llama-cpp/ollama），可空
     * @return 兼容会话
     */
    public Optional<RuntimeSession> findServer(long tenantId, String preferredNode, String engine) {
        return findServers(tenantId, preferredNode, engine).stream().findFirst();
    }

    /** 查找所有兼容推理运行时（指定节点优先）。 */
    public List<RuntimeSession> findServers(long tenantId, String preferredNode, String engine) {
        List<RuntimeSession> candidates = byNodeId.values().stream()
                .filter(s -> s.getRuntimeType().isInferenceRuntime()
                        && s.getTenantId() == tenantId
                        && s.isAuthenticated()
                        && supportsEngine(s, engine))
                .toList();
        if (preferredNode != null && !preferredNode.isBlank()) {
            List<RuntimeSession> preferred = candidates.stream()
                    .filter(s -> preferredNode.equals(s.getNodeId())).toList();
            if (!preferred.isEmpty()) {
                return preferred;
            }
        }
        List<RuntimeSession> ordered = new java.util.ArrayList<>();
        candidates.stream()
                .filter(s -> s.getNodeId() != null && s.getNodeId().contains("inference-worker"))
                .forEach(ordered::add);
        candidates.stream().filter(s -> !ordered.contains(s)).forEach(ordered::add);
        return ordered;
    }

    /** 判断运行时是否声明/兼容指定引擎。 */
    private boolean supportsEngine(RuntimeSession session, String engine) {
        String normalized = normalizeEngine(engine);
        if (normalized.isEmpty() || "auto".equals(normalized)) {
            return true;
        }
        WsPayloads.RuntimeCapabilities caps = session.getRuntimeCapabilities();
        if (caps != null && caps.backends() != null && !caps.backends().isEmpty()) {
            return caps.backends().stream()
                    .map(RuntimeSessionRegistry::normalizeEngine)
                    .anyMatch(normalized::equals);
        }
        // 旧节点未上报 backends 时的兼容判断：非 ollama/llama-cpp 只能由 inference-worker 承接。
        String node = session.getNodeId() == null ? "" : session.getNodeId().toLowerCase();
        if ("ollama".equals(normalized) || "llama-cpp".equals(normalized)) {
            return true;
        }
        return node.contains("inference-worker");
    }

    /** 引擎名归一化。 */
    private static String normalizeEngine(String engine) {
        String value = engine == null ? "" : engine.trim().toLowerCase();
        return switch (value) {
            case "llamacpp", "llama_cpp" -> "llama-cpp";
            default -> value;
        };
    }

    /** 按节点查运行时（停止定向）。 */
    public Optional<RuntimeSession> findNode(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return Optional.empty();
        }
        return byNodeId.values().stream()
                .filter(s -> nodeId.equals(s.getNodeId()) && s.isAuthenticated())
                .findFirst();
    }

    /** 全部会话快照。 */
    public List<RuntimeSession> all() {
        return List.copyOf(byNodeId.values());
    }
}
