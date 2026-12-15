/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.node.adapter.web.dto.EngineDeployRequest;
import com.maas.node.app.port.EngineCatalog;
import com.maas.node.app.port.ModelCatalog;
import com.maas.node.app.support.MemoryEstimator;
import com.maas.node.app.support.PlaceholderRenderer;
import com.maas.node.domain.entity.Node;
import com.maas.node.domain.entity.NodeComponent;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 引擎部署（P2）：按节点后端选择清单镜像，渲染启动模板并复用组件编排下发。
 *
 * <p>分层：app/service。模型供给为节点本地路径（约定 /models/&lt;name&gt;，MinIO 下发后续）。</p>
 */
@Service
public class EngineDeploymentService {

    private final NodeRegistryService registryService;
    private final EngineCatalog engineCatalog;
    private final EngineResolver engineResolver;
    private final ModelCatalog modelCatalog;
    private final NodeComponentService componentService;
    private final ObjectMapper objectMapper;
    private final String registryHost;

    public EngineDeploymentService(NodeRegistryService registryService, EngineCatalog engineCatalog,
                                   EngineResolver engineResolver, ModelCatalog modelCatalog,
                                   NodeComponentService componentService, ObjectMapper objectMapper,
                                   @org.springframework.beans.factory.annotation.Value("${maas.node.registry-host:}") String registryHost) {
        this.registryService = registryService;
        this.engineCatalog = engineCatalog;
        this.engineResolver = engineResolver;
        this.modelCatalog = modelCatalog;
        this.componentService = componentService;
        this.objectMapper = objectMapper;
        this.registryHost = registryHost;
    }

    /** 本地命名空间（public/、maas/）补全 registry 主机，供节点拉取。 */
    private String qualify(String image) {
        return com.maas.node.app.support.ImageRefResolver.qualify(image, registryHost);
    }

    /**
     * 在节点上部署引擎容器。
     *
     * @param nodeId   节点 ID
     * @param engineId 引擎 ID（清单）
     * @param req      部署参数
     * @return 组件记录
     */
    public NodeComponent deploy(String nodeId, String engineId, EngineDeployRequest req) {
        Node node = registryService.require(nodeId);
        JsonNode capability = capabilityOf(node);
        EngineResolver.EngineCompatibility engine = engineResolver.resolve(capability).engines().stream()
                .filter(e -> engineId.equals(e.engine()))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "引擎不可用于该节点: " + engineId));
        if (engine.image() == null || engine.image().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "该节点无适配后端镜像: " + engineId);
        }
        JsonNode manifest = engineCatalog.engines().stream()
                .filter(e -> engineId.equals(e.path("id").asText()))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "引擎清单缺失: " + engineId));

        MemoryEstimator.ModelMeta meta = modelCatalog.meta(req.modelId(), node.getTenantId());
        String name = req.name() == null || req.name().isBlank()
                ? engineId + "-" + req.modelId() : req.name().trim();
        Map<String, String> vars = buildVars(req, meta, manifest, name);

        JsonNode launch = manifest.path("launch");
        int port = req.port() != null ? req.port()
                : launch.path("port").asInt(8080);
        vars.put("port", String.valueOf(port));

        List<String> command = renderArgs(launch.path("args_template"), vars);
        Map<String, String> env = renderEnv(launch.path("env_template"), vars);
        int gpuCount = req.gpuCount() != null ? req.gpuCount()
                : ("cpu".equals(engine.backend()) || "metal".equals(engine.backend()) ? 0 : 1);

        String[] imageRef = splitImageRef(qualify(engine.image()));
        WsPayloads.ComponentPort componentPort =
                new WsPayloads.ComponentPort("http", port, null, "tcp");
        WsPayloads.ComponentResources resources =
                new WsPayloads.ComponentResources(null, null, gpuCount, null);

        return componentService.deploy(node.getNodeId(), new NodeComponentService.DeployCmd(
                "engine", name, imageRef[0], imageRef[1], 1, env, List.of(componentPort),
                resources, null, "unless-stopped", "INFO", command, false));
    }

    /** 构造模板变量（白名单见 runtime-contract.md）。 */
    private Map<String, String> buildVars(EngineDeployRequest req, MemoryEstimator.ModelMeta meta,
                                          JsonNode manifest, String name) {
        Map<String, String> vars = new HashMap<>();
        String modelPath = req.modelPath();
        if (modelPath == null || modelPath.isBlank()) {
            modelPath = "/models/" + sanitize(name);
        }
        vars.put("model_path", modelPath);
        vars.put("model_name", name);
        vars.put("served_model_name", name);
        vars.put("host", "0.0.0.0");
        vars.put("gpu_memory_utilization",
                String.valueOf(req.gpuMemoryUtilization() != null ? req.gpuMemoryUtilization() : 0.9));
        int maxLen = req.maxModelLen() != null ? req.maxModelLen()
                : (req.contextLength() != null ? req.contextLength()
                : (meta.contextLength() != null ? meta.contextLength() : 4096));
        vars.put("max_model_len", String.valueOf(maxLen));
        vars.put("tensor_parallel_size",
                String.valueOf(req.tensorParallelSize() != null ? req.tensorParallelSize() : 1));
        vars.put("pipeline_parallel_size", "1");
        vars.put("lora_paths", "");
        vars.put("model_format", meta.weightFormat() == null ? "" : meta.weightFormat());
        return vars;
    }

    private List<String> renderArgs(JsonNode argsTemplate, Map<String, String> vars) {
        if (!argsTemplate.isArray()) {
            return null;
        }
        List<String> args = new ArrayList<>();
        argsTemplate.forEach(a -> args.add(PlaceholderRenderer.render(a.asText(), vars)));
        return args;
    }

    private Map<String, String> renderEnv(JsonNode envTemplate, Map<String, String> vars) {
        if (!envTemplate.isObject()) {
            return null;
        }
        Map<String, String> env = new LinkedHashMap<>();
        envTemplate.fields().forEachRemaining(e ->
                env.put(e.getKey(), PlaceholderRenderer.render(e.getValue().asText(), vars)));
        return env;
    }

    /**
     * "repo:tag@sha256:..." → {完整引用(含 digest), 纯标签}。
     *
     * <p>image 存完整引用（node-agent 发现末段含 ':' 时按原样使用，保留 digest）；
     * tag 仅存纯标签（避免超过 DB 64 长度）。</p>
     */
    public static String[] splitImageRef(String ref) {
        int at = ref.lastIndexOf('@');
        String base = at > 0 ? ref.substring(0, at) : ref;
        int slash = base.lastIndexOf('/');
        int colon = base.lastIndexOf(':');
        String tag = colon > slash ? base.substring(colon + 1) : "latest";
        return new String[]{ref, tag};
    }

    private JsonNode capabilityOf(Node node) {
        if (node.getCapabilityJson() == null || node.getCapabilityJson().isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(node.getCapabilityJson());
        } catch (Exception ignored) {  // noqa: BLE001
            return null;
        }
    }

    private static String sanitize(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "-");
    }
}
