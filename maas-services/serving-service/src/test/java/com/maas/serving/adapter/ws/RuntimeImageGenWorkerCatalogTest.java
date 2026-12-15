/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ImageGenWorker 能力筛选与单槽位预留。 */
class RuntimeImageGenWorkerCatalogTest {

    private RuntimeSession session() {
        return session("imagegen-1", null);
    }

    private RuntimeSession session(String nodeId, String loadedBaseDigest) {
        return session(nodeId, loadedBaseDigest, false);
    }

    private RuntimeSession session(String nodeId, String loadedBaseDigest,
                                   boolean imageConditioning) {
        RuntimeSession session = new RuntimeSession(Mockito.mock(WebSocketSession.class));
        session.bind(nodeId, WsRuntimeType.IMAGEGEN_WORKER, 0);
        session.markAuthenticated();
        session.setRuntimeCapabilities(new WsPayloads.RuntimeCapabilities(
                false, Map.of(), new WsPayloads.ImageGenCapabilities(
                "qwen-image", loadedBaseDigest, 1024, false, false, false, false,
                List.of("euler"), imageConditioning, imageConditioning ? 1 : 0,
                imageConditioning ? List.of("subject") : List.of())));
        return session;
    }

    @Test
    void acquireFiltersCapabilityAndReservesSingleSlot() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session());
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler").isPresent());
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler").isEmpty());
        assertTrue(catalog.list(1L).get(0).busy());

        catalog.release("imagegen-1");
        assertFalse(catalog.list(1L).get(0).busy());
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler").isPresent());
    }

    @Test
    void heartbeatRestoresBusyAfterServingRestart() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session());
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        assertFalse(catalog.list(1L).get(0).busy());
        catalog.heartbeat("imagegen-1");

        assertTrue(catalog.list(1L).get(0).busy());
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler").isEmpty());
    }

    @Test
    void acquirePrefersWorkerWithLoadedBaseDigest() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session("imagegen-a", "sha256:base-a"));
        registry.register(session("imagegen-b", "sha256:base-b"));
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        ImageGenWorkerCatalog.Worker selected = catalog.acquire(
                1L, 1024, 1024, false, "euler", "sha256:base-b").orElseThrow();

        assertEquals("imagegen-b", selected.nodeId());
    }

    @Test
    void conditionCapabilityFiltersAcquireAndCompatibility() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session("imagegen-no-condition", null, false));
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        assertFalse(catalog.hasCompatibleWorker(1L, 1024, 1024, false, "euler", true));
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler", true, null).isEmpty());

        registry.register(session("imagegen-condition", null, true));
        assertTrue(catalog.hasCompatibleWorker(1L, 1024, 1024, false, "euler", true));
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "euler", true, null)
                .orElseThrow().imageConditioning());
    }

    @Test
    void compatibilityQueriesDistinguishOnlineAndCapability() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session());
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        assertTrue(catalog.hasOnlineWorkers(1L));
        assertTrue(catalog.hasCompatibleWorker(1L, 1024, 1024, false, "euler"));
        assertFalse(catalog.hasCompatibleWorker(1L, 1536, 1024, false, "euler"));
        assertFalse(catalog.hasCompatibleWorker(1L, 1024, 1024, true, "euler"));
        assertFalse(catalog.hasCompatibleWorker(1L, 1024, 1024, false, "ddim"));
    }

    @Test
    void acquireRejectsUnsupportedRequirements() {
        RuntimeSessionRegistry registry = new RuntimeSessionRegistry();
        registry.register(session());
        RuntimeImageGenWorkerCatalog catalog = new RuntimeImageGenWorkerCatalog(registry, 600);

        assertTrue(catalog.acquire(1L, 2048, 1024, false, "euler").isEmpty());
        assertTrue(catalog.acquire(1L, 1024, 1024, true, "euler").isEmpty());
        assertTrue(catalog.acquire(1L, 1024, 1024, false, "ddim").isEmpty());
        assertEquals(1, catalog.list(1L).size());
        assertFalse(catalog.list(1L).get(0).busy());
    }
}
