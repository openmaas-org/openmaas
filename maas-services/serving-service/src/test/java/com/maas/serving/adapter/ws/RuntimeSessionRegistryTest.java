/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** 运行时引擎兼容过滤：vLLM 不得回退到 legacy Ollama。 */
class RuntimeSessionRegistryTest {

    @Test
    void selectsCompatibleRuntimeOnly() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        RuntimeSession ollama = session("model-ollama-worker-1", WsRuntimeType.OLLAMA_WORKER,
                List.of("ollama", "llama-cpp"));
        RuntimeSession inference = session("model-inference-worker-1",
                WsRuntimeType.MODEL_INFERENCE_WORKER,
                List.of("vllm", "transformers", "llama-cpp"));
        registry.register(ollama);
        registry.register(inference);

        assertEquals("model-inference-worker-1",
                registry.findServer(0, "", "vllm").orElseThrow().getNodeId());
        assertEquals("model-ollama-worker-1",
                registry.findServer(0, "", "ollama").orElseThrow().getNodeId());
        assertTrue(registry.findServer(0, "", "tgi").isEmpty());
    }

    @Test
    void selectsNewOllamaWorkerAndInferenceWorker() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session("model-ollama-worker-1", WsRuntimeType.OLLAMA_WORKER,
                List.of("ollama", "dry-run")));
        registry.register(session("model-inference-worker-1", WsRuntimeType.MODEL_INFERENCE_WORKER,
                List.of("vllm", "llama-cpp")));

        assertEquals("model-ollama-worker-1",
                registry.findServer(0, "", "ollama").orElseThrow().getNodeId());
        assertEquals("model-inference-worker-1",
                registry.findServer(0, "", "vllm").orElseThrow().getNodeId());
    }

    private RuntimeSession session(String nodeId, WsRuntimeType type, List<String> backends) {
        RuntimeSession session = new RuntimeSession(mock(WebSocketSession.class));
        session.bind(nodeId, type, 0);
        session.markAuthenticated();
        if (!backends.isEmpty()) {
            session.setRuntimeCapabilities(new WsPayloads.RuntimeCapabilities(
                    false, Map.of(), null, backends));
        }
        return session;
    }
}
