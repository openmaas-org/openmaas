/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.node.app.service.NodeRegistryService;
import com.maas.node.domain.entity.Node;
import com.maas.common.core.exception.BizException;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.domain.repository.NodeComponentRepository;
import com.maas.node.domain.repository.NodeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.OffsetDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 节点注册/心跳/离线集成测试：真实 PostgreSQL（Testcontainers）+ 真实 WS 端点。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class NodeRegistryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_node").withUsername("maas").withPassword("maas");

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
    private static final String NODE_ID = "itnode000001";

    @LocalServerPort
    private int port;

    @Autowired
    private NodeRegistryService registryService;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeComponentRepository componentRepository;

    @Test
    @DisplayName("WS 注册→在线落库；心跳刷新；离线巡检")
    void registerHeartbeatOffline() throws Exception {
        var received = new CopyOnWriteArrayList<String>();
        var ackLatch = new CountDownLatch(1);
        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://localhost:" + port + "/ws/node-agent"),
                        new WebSocket.Listener() {
                            @Override
                            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data,
                                                             boolean last) {
                                received.add(data.toString());
                                if (data.toString().contains("AUTH_ACK")) {
                                    ackLatch.countDown();
                                }
                                webSocket.request(1);
                                return null;
                            }
                        }).join();

        ws.sendText(envelope("AUTH", "n1", MAPPER.createObjectNode().put("token", "test-token")), true);
        assertTrue(ackLatch.await(5, TimeUnit.SECONDS), "AUTH_ACK not received");

        ws.sendText(envelope("NODE_AGENT_REGISTER", "n1", registerPayload()), true);
        Node node = awaitNode();
        assertEquals(Node.STATUS_ONLINE, node.getStatus());
        assertEquals("amd", node.getVendor());
        assertEquals(1, node.getGpuCount());
        assertNotNull(node.getRegisteredAt());

        ws.sendText(envelope("NODE_AGENT_HEARTBEAT", "n1", heartbeatPayload()), true);
        awaitComponentCount(1);

        // 离线巡检：把心跳置老于阈值
        Node current = nodeRepository.findByNodeId(NODE_ID).orElseThrow();
        current.setLastHeartbeatAt(OffsetDateTime.now().minusSeconds(120));
        nodeRepository.update(current);
        int affected = registryService.markOffline(60);
        assertTrue(affected >= 1);
        assertEquals(Node.STATUS_OFFLINE,
                nodeRepository.findByNodeId(NODE_ID).orElseThrow().getStatus());

        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
    }

    private Node awaitNode() throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            var found = nodeRepository.findByNodeId(NODE_ID);
            if (found.isPresent()) {
                return found.get();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("node not registered within 3s");
    }

    private void awaitComponentCount(int expected) throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            var found = nodeRepository.findByNodeId(NODE_ID);
            if (found.isPresent() && found.get().getComponentCount() == expected) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("component count not updated within 3s");
    }

    private String envelope(String type, String msgId, ObjectNode payload) throws Exception {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("type", type);
        node.put("msgId", msgId);
        node.put("runtimeType", "node-agent");
        node.put("nodeId", NODE_ID);
        node.put("tenantId", 0);
        node.put("timestamp", System.currentTimeMillis());
        node.set("payload", payload);
        return MAPPER.writeValueAsString(node);
    }

    private ObjectNode registerPayload() {
        ObjectNode gpu = MAPPER.createObjectNode();
        gpu.put("index", 0).put("vendor", "amd").put("name", "Radeon 8060S").put("rocmVersion", "7.2");
        ArrayNode gpus = MAPPER.createArrayNode().add(gpu);
        ObjectNode env = MAPPER.createObjectNode();
        env.set("gpus", gpus);
        env.put("rocmVersion", "7.2").put("pythonVersion", "3.11.9").put("os", "Ubuntu 22.04");
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("hostname", "it-node").put("ipAddress", "10.0.0.9").put("agentVersion", "0.1.0");
        payload.set("env", env);
        payload.set("components", MAPPER.createArrayNode());
        return payload;
    }

    private ObjectNode heartbeatPayload() {
        ObjectNode comp = MAPPER.createObjectNode();
        comp.put("componentId", "9001").put("role", "model-server")
                .put("name", "infer-worker-1").put("status", "running");
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("ts", OffsetDateTime.now().toString());
        payload.set("components", MAPPER.createArrayNode().add(comp));
        return payload;
    }

    @Test
    @DisplayName("心跳组件对账：digest 规范化；单个坏组件不阻断心跳")
    void heartbeatReconcileNormalizesTagAndIsolatesBadComponent() throws Exception {
        String nodeId = "reconcile001";
        WsPayloads.NodeAgentRegister reg = MAPPER.readValue(registerPayload().toString(),
                WsPayloads.NodeAgentRegister.class);
        registryService.register(nodeId, 0L, reg);

        ObjectNode good = MAPPER.createObjectNode();
        good.put("componentId", "platform:imagegen-worker")
                .put("role", "imagegen-worker").put("name", "imagegen-worker")
                .put("status", "running")
                .put("tag", "rocm-0.1.11@sha256:e1d50f8be908491519e499d472760e23d29915ad398642ff7c8e29dd29de1615");
        ObjectNode bad = MAPPER.createObjectNode();
        bad.put("componentId", "x".repeat(40))
                .put("role", "unknown").put("name", "bad").put("status", "running");
        ObjectNode payload = MAPPER.createObjectNode();
        payload.put("ts", OffsetDateTime.now().toString());
        payload.set("components", MAPPER.createArrayNode().add(good).add(bad));
        WsPayloads.NodeAgentHeartbeat heartbeat = MAPPER.treeToValue(payload,
                WsPayloads.NodeAgentHeartbeat.class);

        registryService.heartbeat(nodeId, heartbeat);

        NodeComponent saved = componentRepository
                .findByComponentId("platform:imagegen-worker").orElseThrow();
        assertTrue(saved.getTag().length() <= 64);
        assertTrue(saved.getTag().startsWith("rocm-0.1.11"));
        assertTrue(saved.getImageDigest() == null || saved.getImageDigest().startsWith("sha256:"));
        assertTrue(nodeRepository.findByNodeId(nodeId).orElseThrow().getStatus() != null);
    }

    @Test
    @DisplayName("生命周期：禁用拒绝复活 / 移除排空+墓碑 / 彻底删除")
    void lifecycle() throws Exception {
        String nodeId = "lifecycle001";
        WsPayloads.NodeAgentRegister reg = MAPPER.readValue(registerPayload().toString(),
                WsPayloads.NodeAgentRegister.class);
        registryService.register(nodeId, 0L, reg);
        NodeComponent c = new NodeComponent();
        c.setComponentId("life-comp-1");
        c.setNodeId(nodeId);
        c.setRole("model-server");
        c.setName("infer-worker-1");
        c.setStatus("running");
        c.setReplicas(1);
        componentRepository.save(c);

        // 禁用后拒绝再注册（修复“禁用被覆盖”）
        registryService.setStatus(nodeId, Node.STATUS_DISABLED);
        assertThrows(BizException.class, () -> registryService.register(nodeId, 0L, reg));

        // 移除：组件 removed + 节点 decommissioned（墓碑）
        registryService.setStatus(nodeId, Node.STATUS_ONLINE); // 先启用
        registryService.decommission(nodeId);
        assertEquals(Node.STATUS_DECOMMISSIONED,
                nodeRepository.findByNodeId(nodeId).orElseThrow().getStatus());
        assertEquals(NodeComponent.STATUS_REMOVED,
                componentRepository.findByComponentId("life-comp-1").orElseThrow().getStatus());

        // 彻底删除
        registryService.purge(nodeId);
        assertTrue(nodeRepository.findByNodeId(nodeId).isEmpty());
    }
}
