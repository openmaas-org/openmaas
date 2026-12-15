/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.app.service.ImageGenPolicyService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** imagegen worker 手动卸载指令。 */
class WebSocketImageGenCommandSenderTest {

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    void unloadSendsConfigUpdate() throws Exception {
        WebSocketSession ws = mock(WebSocketSession.class);
        when(ws.isOpen()).thenReturn(true);
        RuntimeSession session = new RuntimeSession(ws);
        session.bind("imagegen-1", WsRuntimeType.IMAGEGEN_WORKER, 0);
        session.markAuthenticated();

        RuntimeSessionRegistry registry = mock(RuntimeSessionRegistry.class);
        when(registry.findNode("imagegen-1")).thenReturn(Optional.of(session));
        ObjectMapper mapper = new ObjectMapper();
        WebSocketImageGenCommandSender sender = new WebSocketImageGenCommandSender(
                registry, new WsEnvelopeCodec(mapper), mapper, 300, "maas-models", false,
                mock(ImageGenPolicyService.class));

        TenantContext.set(0L);
        assertTrue(sender.unload("imagegen-1", "manual"));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(ws).sendMessage(captor.capture());
        JsonNode root = mapper.readTree(captor.getValue().getPayload());
        assertEquals("CONFIG_UPDATE", root.path("type").asText());
        assertEquals("unload_model", root.path("payload").path("params").path("action").asText());
        assertEquals("manual", root.path("payload").path("params").path("reason").asText());
    }

    @Test
    void unloadReturnsFalseForUnknownWorker() {
        RuntimeSessionRegistry registry = mock(RuntimeSessionRegistry.class);
        when(registry.findNode("missing")).thenReturn(Optional.empty());
        ObjectMapper mapper = new ObjectMapper();
        WebSocketImageGenCommandSender sender = new WebSocketImageGenCommandSender(
                registry, new WsEnvelopeCodec(mapper), mapper, 300, "maas-models", false,
                mock(ImageGenPolicyService.class));

        TenantContext.set(0L);
        assertFalse(sender.unload("missing", "manual"));
    }
}
