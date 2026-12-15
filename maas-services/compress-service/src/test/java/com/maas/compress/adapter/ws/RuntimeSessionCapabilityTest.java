/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import com.maas.common.runtime.ws.WsRuntimeType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 压缩节点能力路由测试。 */
class RuntimeSessionCapabilityTest {

    @Test
    void emptyCapabilitiesCompatibleWithAllMethods() {
        RuntimeSession session = new RuntimeSession(null);
        assertTrue(session.supports("gguf"));
        assertTrue(session.supports(null));
    }

    @Test
    void registrySelectsNodeByMethod() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session("cpu-worker", List.of("gptq", "awq", "prune")));
        registry.register(session("gguf-worker", List.of("gguf")));

        assertEquals("gguf-worker", registry.findCompressor(0L, "gguf").orElseThrow().getNodeId());
        assertEquals("cpu-worker", registry.findCompressor(0L, "awq").orElseThrow().getNodeId());
        assertEquals(2, registry.findCompressors(0L).size());
    }

    private static RuntimeSession session(String nodeId, List<String> backends) {
        RuntimeSession session = new RuntimeSession(null);
        session.bind(nodeId, WsRuntimeType.MODEL_COMPRESSOR, 0L);
        session.setBackends(backends);
        session.markAuthenticated();
        return session;
    }
}
