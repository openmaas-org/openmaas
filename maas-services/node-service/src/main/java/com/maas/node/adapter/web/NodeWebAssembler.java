/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.node.adapter.web.dto.NodeComponentResponse;
import com.maas.node.adapter.web.dto.NodeResponse;
import com.maas.node.domain.entity.Node;
import com.maas.node.app.support.NodeArch;
import com.maas.node.app.service.NodeRegistryService;
import com.maas.node.domain.entity.NodeComponent;
import com.maas.node.domain.statemachine.ComponentStateMachine;
import com.maas.node.domain.repository.NodeRepository;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/**
 * 节点 web 装配器。
 *
 * <p>分层：adapter/web。</p>
 */
@Component
public class NodeWebAssembler {

    private final ObjectMapper objectMapper;
    private final NodeRegistryService registryService;
    private final NodeRepository nodeRepository;

    public NodeWebAssembler(ObjectMapper objectMapper, NodeRegistryService registryService,
                            NodeRepository nodeRepository) {
        this.objectMapper = objectMapper;
        this.registryService = registryService;
        this.nodeRepository = nodeRepository;
    }

    /** 节点 → 视图（详情，可能触发 registry 查询）。 */
    public NodeResponse toResponse(Node node) {
        if (node == null) {
            return null;
        }
        return buildNode(node, registryService.buildUpdateInfo(node));
    }

    /** 节点列表 → 视图（不触发 registry 查询，更新信息仅用缓存）。 */
    public java.util.List<NodeResponse> toNodeResponses(java.util.List<Node> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return java.util.List.of();
        }
        return nodes.stream().map(n -> buildNode(n, registryService.buildUpdateInfoCached(n))).toList();
    }

    private NodeResponse buildNode(Node node, NodeRegistryService.AgentUpdateInfo update) {
        var env = readJson(node.getEnvJson());
        String architecture = NodeArch.normalize(env == null ? null : env.path("arch").asText(null));
        boolean available = update != null && update.updateAvailable();
        return new NodeResponse(node.getNodeId(), node.getHostname(), node.getIpAddress(), architecture,
                node.getStatus(), node.getAgentVersion(), node.getAgentImage(), node.getAgentDigest(),
                node.getAgentUpdatedAt(), available, update, node.getVendor(),
                node.getGpuCount(), node.getComponentCount(), node.isDisabled(),
                readJson(node.getEnvJson()), readJson(node.getCapabilityJson()),
                node.getLastHeartbeatAt(), node.getRegisteredAt());
    }

    /** 组件 → 视图（含节点信息、镜像引用、env 掩码）。 */
    public NodeComponentResponse toResponse(NodeComponent c) {
        if (c == null) {
            return null;
        }
        return build(c, nodeRepository.findByNodeId(c.getNodeId()).orElse(null));
    }

    /** 批量组装（一次查询节点，避免 N+1）。 */
    public java.util.List<NodeComponentResponse> toComponentResponses(java.util.List<NodeComponent> list) {
        if (list == null || list.isEmpty()) {
            return java.util.List.of();
        }
        java.util.Set<String> nodeIds = list.stream().map(NodeComponent::getNodeId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        java.util.Map<String, Node> nodes = nodeRepository.findByNodeIds(nodeIds).stream()
                .collect(java.util.stream.Collectors.toMap(Node::getNodeId, n -> n, (a, b) -> a));
        return list.stream().map(c -> build(c, nodes.get(c.getNodeId()))).toList();
    }

    private NodeComponentResponse build(NodeComponent c, Node node) {
        String hostname = null;
        String arch = null;
        if (node != null) {
            hostname = node.getHostname();
            arch = NodeArch.normalize(readArch(node.getEnvJson()));
        }
        String nodeStatus = node == null ? null : node.getStatus();
        boolean nodeDisabled = node != null && node.isDisabled();
        boolean nodeOnline = "online".equals(nodeStatus) && !nodeDisabled;
        boolean job = c.isJob();
        return new NodeComponentResponse(c.getComponentId(), c.getNodeId(), c.getRole(),
                com.maas.common.runtime.ws.WsRuntimeType.ofOrNull(c.getRole()) != null,
                c.getName(),
                c.getStatus(), c.getImage(), c.getTag(), c.getReplicas(), readJson(c.getPortsJson()),
                readJson(c.getResourcesJson()), maskEnv(readJson(c.getEnvJson())), c.getContainerId(),
                c.getLogLevel(), c.getErrorMessage(), c.getDeployedAt(), hostname, arch,
                imageRef(c.getImage(), c.getTag()), c.getCreatedAt(), c.getUpdatedAt(),
                c.getPrevImage(), c.getPrevTag(), readJson(c.getVolumesJson()), c.getRestartPolicy(),
                c.getImageDigest(), c.getImagePlatform(), c.getLastStartedAt(), c.getHealth(),
                job ? "job" : "service", c.jobId(), c.isBuiltin(), nodeStatus, nodeDisabled,
                c.getArchivedAt(),
                c.isArchived() ? java.util.List.of()
                        : ComponentStateMachine.allowedActions(c.getStatus(), nodeOnline, job,
                        c.isBuiltin()));
    }

    private String readArch(String envJson) {
        JsonNode node = readJson(envJson);
        return node == null ? null : node.path("arch").asText(null);
    }

    private String imageRef(String image, String tag) {
        if (image == null) {
            return null;
        }
        String last = image.substring(image.lastIndexOf('/') + 1);
        return last.contains(":") ? image : image + ":" + (tag == null ? "" : tag);
    }

    /** 掩码敏感环境变量（TOKEN/PASSWORD/SECRET/KEY）。 */
    private JsonNode maskEnv(JsonNode env) {
        if (env == null || !env.isObject()) {
            return env;
        }
        ObjectNode out = objectMapper.createObjectNode();
        env.fields().forEachRemaining(e -> {
            String k = e.getKey().toUpperCase();
            boolean sensitive = k.contains("TOKEN") || k.contains("PASSWORD") || k.contains("SECRET") || k.contains("KEY");
            out.put(e.getKey(), sensitive && !e.getValue().asText("").isBlank() ? "******" : e.getValue().asText(""));
        });
        return out;
    }

    private JsonNode readJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return null;
        }
    }
}
