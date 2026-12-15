/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.preflight;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 流水线统一预检 API。
 *
 * <p>聚合基模、数据集、制品、训练/推理运行时、推理能力和节点资源检查。</p>
 */
@RestController
@RequestMapping("/api/v1/pipeline")
public class PipelinePreflightController {

    private final WebClient client;

    public PipelinePreflightController(
            @Value("${maas.gateway.self-uri:http://maas-gateway:8080}") String selfUri) {
        this.client = WebClient.builder().baseUrl(selfUri).build();
    }

    /**
     * 执行流水线预检。
     *
     * @param body 预检参数
     * @param exchange 当前请求（透传 JWT/租户）
     * @return 预检结果
     */
    @PostMapping("/preflight")
    public Mono<Map<String, Object>> preflight(@RequestBody Map<String, Object> body,
                                               ServerWebExchange exchange) {
        String baseId = text(body.get("baseModelId"));
        String datasetId = text(body.get("datasetId"));
        String artifactId = text(body.get("artifactId"));
        String nodeId = text(body.get("nodeId"));
        String engine = text(body.get("engine"));
        Mono<JsonNode> base = get(baseId == null ? null : "/api/v1/base-models/" + baseId, exchange);
        Mono<JsonNode> dataset = get(datasetId == null ? null : "/api/v1/datasets/" + datasetId, exchange);
        Mono<JsonNode> artifact = get(artifactId == null ? null : "/api/v1/artifacts/" + artifactId, exchange);
        Mono<JsonNode> training = get("/api/v1/training-runtime/nodes", exchange);
        Mono<JsonNode> serving = get("/api/v1/serving-runtime/nodes", exchange);
        Mono<JsonNode> caps = get("/api/v1/inference-capabilities", exchange);
        Mono<JsonNode> node = get(nodeId == null ? null : "/api/v1/nodes/" + nodeId, exchange);
        return Mono.zip(base, dataset, artifact, training, serving, caps, node)
                .map(t -> evaluate(t.getT1(), t.getT2(), t.getT3(), t.getT4(), t.getT5(),
                        t.getT6(), t.getT7(), engine));
    }


    /**
     * 查询基座 → 数据集 → 训练 → 制品 → 推理 → 评测的全链路血缘。
     *
     * @param baseModelId 基座 ID，可空
     * @param datasetId 数据集 ID，可空
     * @param trainingJobId 训练任务 ID，可空
     * @param artifactId 制品 ID，可空
     * @param endpointId 推理端点 ID，可空
     * @param exchange 当前请求（透传 JWT/租户）
     * @return 血缘节点与评测摘要
     */
    @GetMapping("/lineage")
    public Mono<Map<String, Object>> lineage(
            @RequestParam(required = false) String baseModelId,
            @RequestParam(required = false) String datasetId,
            @RequestParam(required = false) String trainingJobId,
            @RequestParam(required = false) String artifactId,
            @RequestParam(required = false) String endpointId,
            ServerWebExchange exchange) {
        Mono<JsonNode> training = get(trainingJobId == null ? null
                : "/api/v1/training-jobs/" + trainingJobId, exchange);
        Mono<JsonNode> artifact = artifactId != null
                ? get("/api/v1/artifacts/" + artifactId, exchange)
                : training.flatMap(t -> {
                    if (t == null || t.isNull() || t.isMissingNode()) {
                        return Mono.just(nullNode());
                    }
                    return get("/api/v1/artifacts?page=1&size=1&sourceJobId="
                            + t.path("id").asText(), exchange)
                            .map(n -> n.path("records").path(0));
                });
        Mono<JsonNode> endpoint = get(endpointId == null ? null
                : "/api/v1/inference-endpoints/" + endpointId, exchange);
        return Mono.zip(training, artifact, endpoint).flatMap(t -> {
            JsonNode train = t.getT1();
            JsonNode art = t.getT2();
            JsonNode ep = t.getT3();
            String base = firstText(baseModelId, idOf(ep, "baseModelId"),
                    idOf(art, "baseModelId"), idOf(train, "baseModelId"));
            String data = firstText(datasetId, idOf(train, "datasetId"));
            Mono<JsonNode> baseNode = get(base == null ? null : "/api/v1/base-models/" + base, exchange);
            Mono<JsonNode> dataNode = get(data == null ? null : "/api/v1/datasets/" + data, exchange);
            Mono<JsonNode> evals = get("/api/v1/eval-tasks?page=1&size=100", exchange);
            return Mono.zip(baseNode, dataNode, evals)
                    .map(z -> buildLineage(z.getT1(), z.getT2(), train, art, ep, z.getT3()));
        });
    }

    private Map<String, Object> buildLineage(JsonNode base, JsonNode dataset, JsonNode training,
                                             JsonNode artifact, JsonNode endpoint, JsonNode evals) {
        List<Map<String, Object>> nodes = new ArrayList<>();
        addNode(nodes, "base", "基座模型", base);
        addNode(nodes, "dataset", "数据集", dataset);
        addNode(nodes, "training", "训练任务", training);
        addNode(nodes, "artifact", "模型制品", artifact);
        addNode(nodes, "endpoint", "推理端点", endpoint);
        List<Map<String, Object>> evalTasks = new ArrayList<>();
        String artifactId = idOf(artifact, "id");
        if (evals != null && evals.path("records").isArray()) {
            for (JsonNode e : evals.path("records")) {
                if (artifactId != null && artifactId.equals(idOf(e, "artifactId"))) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", idOf(e, "id"));
                    row.put("name", e.path("name").asText(""));
                    row.put("status", e.path("status").asText(""));
                    row.put("score", e.path("score").isNumber() ? e.path("score").asDouble() : null);
                    evalTasks.add(row);
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("chain", nodes.stream().map(n -> n.get("type") + ":" + n.get("id")).toList());
        out.put("nodes", nodes);
        out.put("evalTasks", evalTasks);
        out.put("generatedAt", Instant.now().toString());
        return out;
    }

    private void addNode(List<Map<String, Object>> nodes, String type, String label, JsonNode value) {
        boolean present = value != null && !value.isNull() && !value.isMissingNode()
                && !value.path("id").asText("").isBlank();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("type", type);
        row.put("label", label);
        row.put("id", present ? idOf(value, "id") : null);
        row.put("name", present ? value.path("name").asText(value.path("displayName").asText("")) : null);
        row.put("status", present ? value.path("status").asText("") : "MISSING");
        nodes.add(row);
    }

    private static String idOf(JsonNode node, String field) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.path(field).asText("");
        return value.isBlank() ? null : value;
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static JsonNode nullNode() {
        return com.fasterxml.jackson.databind.node.NullNode.getInstance();
    }

    private Map<String, Object> evaluate(JsonNode base, JsonNode dataset, JsonNode artifact,
                                         JsonNode training, JsonNode serving, JsonNode caps,
                                         JsonNode node, String engine) {
        List<Map<String, Object>> checks = new ArrayList<>();
        checkBase(base, checks);
        checkDataset(dataset, checks);
        checkArtifact(artifact, base, checks);
        checkRuntime("training-runtime", training, checks);
        checkRuntime("serving-runtime", serving, checks);
        checkEngine(caps, artifact, engine, checks);
        checkNode(node, checks);
        String status = checks.stream().anyMatch(c -> "BLOCK".equals(c.get("status"))) ? "BLOCK"
                : checks.stream().anyMatch(c -> "WARN".equals(c.get("status"))) ? "WARN" : "PASS";
        return Map.of("status", status, "checks", checks, "generatedAt", Instant.now().toString());
    }

    private void checkBase(JsonNode base, List<Map<String, Object>> checks) {
        if (base == null || base.isNull()) {
            add(checks, "base-model", "基座模型", "BLOCK", "不存在或不可访问");
            return;
        }
        String status = base.path("status").asText();
        add(checks, "base-model", "基座模型", "available".equals(status) ? "PASS" : "BLOCK",
                "status=" + status + " modality=" + base.path("modality").asText("-"));
        String license = base.path("licenseType").asText("");
        if (license.isBlank()) {
            add(checks, "license", "许可证", "WARN", "基座未声明许可证");
        } else if (license.toLowerCase().contains("nc") || license.toLowerCase().contains("noncommercial")) {
            add(checks, "license", "许可证", "WARN", "非商用许可证: " + license);
        } else {
            add(checks, "license", "许可证", "PASS", license);
        }
    }

    private void checkDataset(JsonNode dataset, List<Map<String, Object>> checks) {
        if (dataset == null || dataset.isNull()) {
            add(checks, "dataset", "数据集", "BLOCK", "不存在或不可访问");
            return;
        }
        String status = dataset.path("status").asText();
        String scan = dataset.path("scanStatus").asText("");
        if (!"available".equals(status)) {
            add(checks, "dataset", "数据集", "BLOCK", "status=" + status);
        } else if ("blocked".equals(scan)) {
            add(checks, "dataset", "数据集", "BLOCK", "scanStatus=blocked");
        } else if (!"ready".equals(scan)) {
            add(checks, "dataset", "数据集", "WARN", "scanStatus=" + (scan.isBlank() ? "unknown" : scan));
        } else {
            add(checks, "dataset", "数据集", "PASS", "scanStatus=ready");
        }
    }

    private void checkArtifact(JsonNode artifact, JsonNode base, List<Map<String, Object>> checks) {
        if (artifact == null || artifact.isNull()) {
            add(checks, "artifact", "制品", "PASS", "未指定制品");
            return;
        }
        String status = artifact.path("status").asText();
        String type = artifact.path("artifactType").asText();
        String baseId = artifact.path("baseModelId").asText();
        String expected = base == null ? "" : base.path("id").asText();
        if (!"registered".equals(status) && !"available".equals(status)) {
            add(checks, "artifact", "制品", "BLOCK", "status=" + status);
        } else if (!expected.isBlank() && !baseId.isBlank() && !expected.equals(baseId)) {
            add(checks, "artifact", "制品", "BLOCK", "基模不匹配 expected=" + expected + " actual=" + baseId);
        } else {
            add(checks, "artifact", "制品", "PASS", "type=" + type + " base=" + baseId);
        }
    }

    private void checkRuntime(String key, JsonNode nodes, List<Map<String, Object>> checks) {
        boolean online = nodes != null && nodes.isArray()
                && nodes.findValuesAsText("online").contains("true");
        add(checks, key, key, online ? "PASS" : "BLOCK", online ? "存在在线运行时" : "无在线运行时");
    }

    private void checkEngine(JsonNode caps, JsonNode artifact, String engine, List<Map<String, Object>> checks) {
        if (engine == null || engine.isBlank()) {
            add(checks, "inference-engine", "推理引擎", "WARN", "未指定引擎");
            return;
        }
        JsonNode engines = caps == null ? null : caps.path("engines");
        JsonNode hit = null;
        if (engines != null && engines.isArray()) {
            for (JsonNode e : engines) {
                if (engine.equals(e.path("engine").asText())) {
                    hit = e;
                    break;
                }
            }
        }
        if (hit == null || !hit.path("enabled").asBoolean(false)) {
            add(checks, "inference-engine", "推理引擎", "BLOCK", engine + " 不可用");
            return;
        }
        String type = artifact == null ? "" : artifact.path("artifactType").asText();
        if ("adapter".equals(type) && !"vllm".equals(engine)) {
            add(checks, "inference-engine", "推理引擎", "BLOCK", "LoRA adapter 仅支持 vLLM");
        } else {
            add(checks, "inference-engine", "推理引擎", "PASS", engine);
        }
    }

    private void checkNode(JsonNode node, List<Map<String, Object>> checks) {
        if (node == null || node.isNull()) {
            add(checks, "node", "计算节点", "PASS", "未指定节点");
            return;
        }
        String status = node.path("status").asText();
        long disk = node.path("env").path("diskFreeBytes").asLong(0);
        if (!"online".equals(status)) {
            add(checks, "node", "计算节点", "BLOCK", "status=" + status);
        } else if (disk > 0 && disk < 5L * 1024 * 1024 * 1024) {
            add(checks, "node", "计算节点", "WARN", "剩余磁盘 < 5GiB");
        } else {
            add(checks, "node", "计算节点", "PASS", "online");
        }
    }

    private void add(List<Map<String, Object>> checks, String key, String label,
                     String status, String message) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("label", label);
        row.put("status", status);
        row.put("message", message);
        checks.add(row);
    }

    private Mono<JsonNode> get(String path, ServerWebExchange exchange) {
        if (path == null) {
            return Mono.just(com.fasterxml.jackson.databind.node.NullNode.getInstance());
        }
        WebClient.RequestHeadersSpec<?> spec = client.get().uri(path);
        String auth = exchange.getRequest().getHeaders().getFirst("Authorization");
        String tenant = exchange.getRequest().getHeaders().getFirst("X-Tenant-Id");
        if (auth != null) {
            spec = spec.header("Authorization", auth);
        }
        if (tenant != null) {
            spec = spec.header("X-Tenant-Id", tenant);
        }
        return spec.retrieve().bodyToMono(JsonNode.class)
                .map(n -> n.path("data"))
                .defaultIfEmpty(com.fasterxml.jackson.databind.node.NullNode.getInstance())
                .onErrorResume(ex -> Mono.just(
                        com.fasterxml.jackson.databind.node.NullNode.getInstance()));
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value).trim();
    }
}
