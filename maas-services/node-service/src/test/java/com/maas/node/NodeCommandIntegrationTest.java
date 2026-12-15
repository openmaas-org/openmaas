/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 组件编排往返测试：WS 假 agent（注册→收 NODE_CMD→回报状态/结果）+ REST 下发。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class NodeCommandIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_node_cmd").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () -> url.contains("?")
                ? url + "&stringtype=unspecified&currentSchema=node"
                : url + "?stringtype=unspecified&currentSchema=node");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.node.bootstrap-token", () -> "test-token");
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String NODE = "itcmd0000001";

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeComponentRepository componentRepository;

    @Test
    @DisplayName("部署组件：下发 NODE_CMD→agent 回报→组件 running")
    void deployComponentRoundTrip() throws Exception {
        var received = new CopyOnWriteArrayList<String>();
        var authLatch = new CountDownLatch(1);
        var cmdLatch = new CountDownLatch(1);
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws/node-agent"),
                        new WebSocket.Listener() {
                            @Override
                            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data,
                                                             boolean last) {
                                String text = data.toString();
                                received.add(text);
                                if (text.contains("AUTH_ACK")) {
                                    authLatch.countDown();
                                }
                                if (text.contains("NODE_CMD")) {
                                    cmdLatch.countDown();
                                    maybeAnswerLogTail(webSocket, text);
                                }
                                webSocket.request(1);
                                return null;
                            }
                        }).join();

        ws.sendText(envelope("AUTH", "a1", MAPPER.createObjectNode().put("token", "test-token")), true);
        assertTrue(authLatch.await(5, TimeUnit.SECONDS), "AUTH_ACK missing");
        ws.sendText(envelope("NODE_AGENT_REGISTER", "r1", registerPayload()), true);
        awaitNode();

        // 部署组件
        String body = MAPPER.writeValueAsString(MAPPER.createObjectNode()
                .put("role", "model-server").put("name", "infer-worker-1")
                .put("image", "maas/model-server").put("tag", "0.1.0")
                .put("replicas", 1).put("restartPolicy", "unless-stopped").put("logLevel", "INFO"));
        MvcResult result = mockMvc.perform(post("/api/v1/nodes/{id}/components", NODE)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("model-server"))
                .andReturn();
        String componentId = MAPPER.readTree(result.getResponse().getContentAsString())
                .path("data").path("componentId").asText();
        assertNotNull(componentId);

        assertTrue(cmdLatch.await(5, TimeUnit.SECONDS), "NODE_CMD not received by agent");
        String commandId = findCommandId(received);

        // agent 回报：运行中 + 指令成功
        ObjectNode status = MAPPER.createObjectNode();
        status.put("componentId", componentId).put("role", "model-server")
                .put("name", "infer-worker-1").put("status", "running").put("containerId", "cid-1");
        ws.sendText(envelope("COMPONENT_STATUS", "s1", status), true);

        ObjectNode cmdResult = MAPPER.createObjectNode();
        cmdResult.put("commandId", commandId).put("componentId", componentId)
                .put("command", "deploy").put("ok", true).put("message", "started");
        ws.sendText(envelope("NODE_CMD_RESULT", "res1", cmdResult), true);

        awaitComponentRunning(componentId);
        mockMvc.perform(get("/api/v1/nodes/{id}/components", NODE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("running"));

        // 日志：GET logs 触发 NODE_CMD(log_tail)，listener 自动回报日志行
        mockMvc.perform(get("/api/v1/components/{id}/logs", componentId).param("tail", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(2));

        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
    }

    /** 收到 log_tail 指令时自动回报两行日志。 */
    private void maybeAnswerLogTail(WebSocket webSocket, String text) {
        try {
            JsonNode node = MAPPER.readTree(text);
            if (!"NODE_CMD".equals(node.path("type").asText())) {
                return;
            }
            JsonNode payload = node.path("payload");
            if (!"log_tail".equals(payload.path("command").asText())) {
                return;
            }
            ObjectNode result = MAPPER.createObjectNode();
            result.put("commandId", payload.path("commandId").asText());
            result.put("componentId", payload.path("componentId").asText());
            result.put("command", "log_tail").put("ok", true);
            ArrayNode lines = MAPPER.createArrayNode().add("line-1").add("line-2");
            result.set("logLines", lines);
            webSocket.sendText(envelope("NODE_CMD_RESULT", "logres", result), true);
        } catch (Exception ignored) {
            // 忽略测试辅助异常
        }
    }

    private String findCommandId(CopyOnWriteArrayList<String> messages) throws Exception {
        for (String text : messages) {
            JsonNode node = MAPPER.readTree(text);
            if ("NODE_CMD".equals(node.path("type").asText())) {
                return node.path("payload").path("commandId").asText();
            }
        }
        return null;
    }

    private void awaitNode() throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            if (nodeRepository.findByNodeId(NODE).isPresent()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("node not registered");
    }

    private void awaitComponentRunning(String componentId) throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            var c = componentRepository.findByComponentId(componentId);
            if (c.isPresent() && "running".equals(c.get().getStatus())) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("component not running");
    }

    private String envelope(String type, String msgId, ObjectNode payload) throws Exception {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("type", type);
        node.put("msgId", msgId);
        node.put("runtimeType", "node-agent");
        node.put("nodeId", NODE);
        node.put("tenantId", 0);
        node.put("timestamp", System.currentTimeMillis());
        node.set("payload", payload);
        return MAPPER.writeValueAsString(node);
    }

    private ObjectNode registerPayload() {
        ObjectNode gpu = MAPPER.createObjectNode();
        gpu.put("index", 0).put("vendor", "nvidia").put("name", "A100");
        ArrayNode gpus = MAPPER.createArrayNode().add(gpu);
        ObjectNode env = MAPPER.createObjectNode();
        env.set("gpus", gpus);
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("hostname", "it-cmd").put("agentVersion", "0.1.0");
        payload.set("env", env);
        payload.set("components", MAPPER.createArrayNode());
        return payload;
    }
}
