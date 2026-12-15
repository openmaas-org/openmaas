/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.service.BuildTaskService;
import com.maas.image.app.service.BuilderPresenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/** image-builder 直连通道：REGISTER/HEARTBEAT/ACK/EVENT。 */
@Component
public class BuilderWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(BuilderWebSocketHandler.class);

    private final BuilderSessionRegistry registry;
    private final BuildTaskService buildTaskService;
    private final BuilderPresenceService presenceService;
    private final ObjectMapper objectMapper;

    public BuilderWebSocketHandler(BuilderSessionRegistry registry, BuildTaskService buildTaskService,
                                   BuilderPresenceService presenceService, ObjectMapper objectMapper) {
        this.registry = registry;
        this.buildTaskService = buildTaskService;
        this.presenceService = presenceService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode node = objectMapper.readTree(message.getPayload());
        String type = node.path("type").asText("");
        switch (type) {
            case "REGISTER" -> {
                registry.register(node.path("nodeId").asText(), session);
                presenceService.touch(node.path("nodeId").asText(), "ws");
            }
            case "HEARTBEAT" -> {
                presenceService.touch(node.path("nodeId").asText(), "ws");
                log.debug("[IMAGE WS] heartbeat nodeId={}", node.path("nodeId").asText());
            }
            case "ACK" -> log.info("[IMAGE WS] builder ACK buildId={}", node.path("buildId").asLong());
            case "EVENT" -> {
                long buildId = node.path("buildId").asLong();
                buildTaskService.ingestEvent(buildId, node.path("event").toString());
            }
            default -> log.warn("[IMAGE WS] unknown message type={}", type);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        registry.remove(session);
        log.info("[IMAGE WS] builder disconnected id={} status={}", session.getId(), status.getCode());
    }
}
