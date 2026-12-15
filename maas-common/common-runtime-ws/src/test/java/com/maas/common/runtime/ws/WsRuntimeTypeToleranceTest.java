/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 运行时类型与组件列表的容错（未知/畸形不应致命，避免心跳被丢弃导致节点误离线）。 */
class WsRuntimeTypeToleranceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legacyModelServerIsNoLongerRecognized() {
        assertEquals(WsRuntimeType.UNKNOWN, WsRuntimeType.fromWire("model-server"));
    }

    @Test
    void unknownRuntimeTypeFallsBackToUnknown() {
        assertEquals(WsRuntimeType.UNKNOWN, WsRuntimeType.fromWire("model-inference-worker-x"));
        assertEquals(WsRuntimeType.UNKNOWN, WsRuntimeType.fromWire(""));
        assertNull(WsRuntimeType.ofOrNull("model-inference-worker-x"));
    }

    @Test
    void knownAndDeprecatedTypesResolve() {
        assertEquals(WsRuntimeType.MODEL_TRAINER, WsRuntimeType.fromWire("model-trainer"));
        assertEquals(WsRuntimeType.MODEL_INFERENCE_WORKER, WsRuntimeType.fromWire("model-inference-worker"));
        assertEquals(WsRuntimeType.IMAGEGEN_WORKER, WsRuntimeType.fromWire("imagegen-worker"));
        assertEquals(WsRuntimeType.SECURITY_CLAMD, WsRuntimeType.fromWire("clamd"));
        assertEquals(WsRuntimeType.MODEL_PROVENANCE, WsRuntimeType.fromWire("provenance"));
    }

    @Test
    void malformedComponentIsSkippedButHeartbeatParses() throws Exception {
        long before = TolerantComponentStatusListDeserializer.skippedTotal();
        String json = """
                {"ts":"1","components":[
                  {"componentId":"c1","role":"model-trainer","status":"running"},
                  {"componentId":"bad","role":"model-inference-worker","ports":"not-an-array"},
                  {"componentId":"c2","role":"unknown-new-role","status":"stopped"}
                ]}
                """;
        WsPayloads.NodeAgentHeartbeat heartbeat = mapper.readValue(json, WsPayloads.NodeAgentHeartbeat.class);
        assertEquals(2, heartbeat.components().size());
        assertEquals("model-trainer", heartbeat.components().get(0).role());
        assertEquals("unknown-new-role", heartbeat.components().get(1).role());
        assertEquals(before + 1, TolerantComponentStatusListDeserializer.skippedTotal());
    }
}
