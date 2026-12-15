/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.pipeline.adapter.web.dto.PipelinePreflightResponse;
import com.maas.pipeline.app.port.PipelineResourceClient;
import com.maas.pipeline.domain.entity.PipelinePreflightSnapshot;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.repository.PipelinePreflightRepository;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.vo.PipelinePathType;
import com.maas.pipeline.domain.vo.PipelineRunStatus;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import com.maas.pipeline.domain.vo.PipelineEventType;
import com.maas.pipeline.domain.vo.PreflightStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线预检服务。
 *
 * <p>分层：app。运行绑定预检；检查项快照不可变，规则升级不重算历史。</p>
 */
@Service
public class PipelinePreflightService {

    private static final String POLICY_VERSION = "p0a-2026-11-10";

    private final PipelineRunRepository runRepository;
    private final PipelinePreflightRepository preflightRepository;
    private final PipelineResourceClient resourceClient;
    private final ObjectMapper objectMapper;
    private final PipelineEventService eventService;

    public PipelinePreflightService(PipelineRunRepository runRepository,
                                    PipelinePreflightRepository preflightRepository,
                                    PipelineResourceClient resourceClient,
                                    ObjectMapper objectMapper,
                                    PipelineEventService eventService) {
        this.runRepository = runRepository;
        this.preflightRepository = preflightRepository;
        this.resourceClient = resourceClient;
        this.objectMapper = objectMapper;
        this.eventService = eventService;
    }

    /**
     * 执行运行预检并保存快照。
     *
     * @param runId 运行 ID
     * @return 预检结果
     */
    @Transactional
    public PipelinePreflightResponse check(String runId) {
        PipelineRun run = runRepository.findByRunId(runId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "流水线运行不存在"));
        if (run.getStatus() == PipelineRunStatus.QUEUED || run.getStatus() == PipelineRunStatus.RUNNING
                || run.getStatus().isTerminal()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "当前运行状态不可预检");
        }
        PipelinePathType path = run.getPathType();
        JsonNode config = readConfig(run.getConfigJson());
        String engine = config.path("engine").asText("vllm");
        String nodeId = config.path("nodeId").asText(null);
        if (nodeId == null || nodeId.isBlank()) {
            nodeId = config.path("training").path("nodeId").asText(null);
        }

        JsonNode artifact = run.getArtifactId() == null ? null : resourceClient.artifact(run.getArtifactId());
        if (artifact != null && run.getBaseModelId() == null && artifact.path("baseModelId").isNumber()) {
            run.setBaseModelId(artifact.path("baseModelId").asLong());
        }
        JsonNode base = run.getBaseModelId() == null ? null : resourceClient.baseModel(run.getBaseModelId());
        JsonNode dataset = run.getDatasetId() == null ? null : resourceClient.dataset(run.getDatasetId());

        JsonNode training = config.path("training");
        String method = training.path("method").asText("lora");
        String trainerId = training.path("trainerId").asText(null);
        String plannedNodeId = nodeId;
        JsonNode plannedNode = plannedNodeId == null || plannedNodeId.isBlank()
                ? null : resourceClient.node(plannedNodeId);
        if ((plannedNodeId == null || plannedNodeId.isBlank())
                && path.stages().contains(PipelineStageKey.TRAINING)) {
            plannedNode = chooseTrainingNode();
            plannedNodeId = plannedNode == null ? null : plannedNode.path("nodeId").asText(null);
        }
        String plannedArch = plannedNode == null ? "" : plannedNode.path("env").path("arch").asText("");
        String plannedImage = training.path("imageOverride").asText("");
        if (plannedImage.isBlank()) {
            plannedImage = config.path("image").asText("");
        }
        String plannedImageSource = plannedImage.isBlank() ? "" : "explicit";
        if (plannedImage.isBlank() && plannedNodeId != null) {
            JsonNode resolved = resourceClient.resolveTrainingImage(method, trainerId,
                    plannedNodeId, plannedArch);
            plannedImage = resolved == null ? "" : resolved.path("image").asText("");
            plannedImageSource = resolved == null ? "" : resolved.path("reason").asText("");
        }

        List<Map<String, Object>> checks = new ArrayList<>();
        if (path.stages().contains(PipelineStageKey.BASE_MODEL)) {
            checkBase(base, checks);
        }
        if (path.stages().contains(PipelineStageKey.DATASET)) {
            checkDataset(dataset, checks);
        }
        if (path.stages().contains(PipelineStageKey.ARTIFACT) && run.getArtifactId() != null) {
            checkArtifact(artifact, base, checks);
        }
        if (path.stages().contains(PipelineStageKey.TRAINING)) {
            checkRuntime("training-runtime", "训练运行时", resourceClient.trainingRuntimeNodes(), checks);
            checkTrainingCompatibility(base, dataset, config, checks);
        }
        if (path.stages().contains(PipelineStageKey.INFERENCE)) {
            checkRuntime("serving-runtime", "推理运行时", resourceClient.servingRuntimeNodes(), checks);
            checkEngine(resourceClient.inferenceCapabilities(), artifact, engine, checks);
        }
        if (path.stages().contains(PipelineStageKey.TRAINING)) {
            checkNode(plannedNode, checks);
            if (plannedNodeId == null || plannedNodeId.isBlank()) {
                add(checks, "training-plan", "训练计划", "BLOCK",
                        "无可用训练节点，无法确定执行节点与镜像", "/components");
            } else if (plannedImage.isBlank()) {
                add(checks, "training-plan", "训练计划", "BLOCK",
                        "无法解析训练镜像 node=" + plannedNodeId, "/components");
            } else {
                add(checks, "training-plan", "训练计划", "PASS",
                        hostname(plannedNode) + " · " + plannedImage,
                        "/nodes/" + plannedNodeId);
            }
        }
        if (path.stages().contains(PipelineStageKey.EVALUATION)
                && !config.hasNonNull("evalSetId")) {
            add(checks, "eval-set", "评测金标集", "BLOCK", "未选择评测金标集", "/eval");
        }

        PreflightStatus status = checks.stream().anyMatch(c -> "BLOCK".equals(c.get("status")))
                ? PreflightStatus.BLOCK
                : checks.stream().anyMatch(c -> "WARN".equals(c.get("status")))
                ? PreflightStatus.WARN : PreflightStatus.PASS;
        PipelinePreflightSnapshot snapshot = new PipelinePreflightSnapshot();
        snapshot.setTenantId(TenantContext.getTenantId());
        snapshot.setRunId(runId);
        snapshot.setStatus(status);
        snapshot.setPolicyVersion(POLICY_VERSION);
        snapshot.setChecksJson(json(checks));
        snapshot.setCheckedBy(currentUserId());
        snapshot.setCheckedAt(OffsetDateTime.now());
        PipelinePreflightSnapshot saved = preflightRepository.save(snapshot);
        run.markPreflighted(status, saved.getId());
        runRepository.update(run);
        eventService.append(runId, null, PipelineEventType.RUN_PREFLIGHTED,
                Map.of("status", status.wire(), "snapshotId", saved.getId()), "preflight");
        return new PipelinePreflightResponse(saved.getId(), status.wire(), POLICY_VERSION,
                checks, plannedNodeId, hostname(plannedNode), plannedImage, plannedImageSource,
                saved.getCheckedAt());
    }

    private JsonNode chooseTrainingNode() {
        JsonNode nodes = resourceClient.nodes();
        if (nodes == null) {
            return null;
        }
        JsonNode rows = nodes.isArray() ? nodes : nodes.path("records");
        if (rows == null || !rows.isArray()) {
            return null;
        }
        JsonNode best = null;
        int bestScore = Integer.MAX_VALUE;
        for (JsonNode node : rows) {
            if (!"online".equals(node.path("status").asText())) {
                continue;
            }
            String vendor = node.path("vendor").asText("");
            String arch = node.path("env").path("arch").asText("").toLowerCase();
            boolean jetson = "nvidia".equalsIgnoreCase(vendor)
                    && (arch.contains("arm") || arch.contains("aarch64"));
            int score = jetson ? 1 : 0;
            if (score < bestScore) {
                bestScore = score;
                best = node;
            }
        }
        return best;
    }

    private static String hostname(JsonNode node) {
        if (node == null) {
            return "—";
        }
        String host = node.path("hostname").asText("");
        return host.isBlank() ? node.path("nodeId").asText("—") : host;
    }

    private void checkBase(JsonNode base, List<Map<String, Object>> checks) {
        if (base == null) {
            add(checks, "base-model", "基座模型", "BLOCK", "不存在或不可访问", "/base-models");
            return;
        }
        String status = base.path("status").asText("");
        add(checks, "base-model", "基座模型", "available".equals(status) ? "PASS" : "BLOCK",
                "status=" + status + " modality=" + base.path("modality").asText("-"),
                "/base-models/" + base.path("id").asText());
        if (!base.path("licenseCommercialOk").asBoolean(true)) {
            add(checks, "license", "许可证", "WARN", "基座声明为非商用许可: "
                    + base.path("licenseType").asText("-"), "/base-models/" + base.path("id").asText());
        } else if (base.path("licenseType").asText("").isBlank()) {
            add(checks, "license", "许可证", "WARN", "基座未声明许可证",
                    "/base-models/" + base.path("id").asText());
        } else {
            add(checks, "license", "许可证", "PASS", base.path("licenseType").asText(), null);
        }
    }

    private void checkTrainingCompatibility(JsonNode base, JsonNode dataset, JsonNode config,
                                            List<Map<String, Object>> checks) {
        JsonNode training = config.path("training");
        String method = training.path("method").asText("lora").toLowerCase();
        String image = training.path("imageOverride").asText("");
        if (image.isBlank()) {
            image = config.path("image").asText("");
        }
        String repo = (base == null ? "" : base.path("sourceRepoId").asText("")).toLowerCase();
        String name = (base == null ? "" : base.path("name").asText("")).toLowerCase();
        if (repo.contains("qwen3") || name.contains("qwen3") || name.contains("qwen-3")) {
            add(checks, "training-compat", "训练兼容性", "BLOCK",
                    "当前训练镜像不支持 Qwen3（transformers 版本过旧）；建议改用 Qwen2.5 或升级训练镜像到 transformers >= 4.51",
                    "/base-models");
        }
        String taskType = dataset == null ? "" : dataset.path("taskType").asText("");
        String modality = dataset == null ? "" : dataset.path("modality").asText("");
        if (("lora".equals(method) || "qlora".equals(method) || "sft".equals(method))
                && !taskType.isBlank() && !"sft".equalsIgnoreCase(taskType)) {
            add(checks, "training-compat", "训练兼容性", "BLOCK",
                    "训练方法 " + method + " 需要 SFT 数据集，当前 taskType=" + taskType,
                    dataset == null ? "/datasets" : "/datasets/" + dataset.path("id").asText());
        } else if (taskType.isBlank()) {
            add(checks, "training-compat", "训练兼容性", "WARN",
                    "数据集未声明 taskType，无法确认与 " + method + " 的适配性", "/datasets");
        } else if (!modality.isBlank() && !"text".equalsIgnoreCase(modality)) {
            add(checks, "training-compat", "训练兼容性", "BLOCK",
                    "当前训练方法需要文本数据集，当前 modality=" + modality, "/datasets");
        } else {
            add(checks, "training-compat", "训练兼容性", "PASS",
                    "method=" + method + " taskType=" + taskType + " modality="
                            + (modality.isBlank() ? "text" : modality), null);
        }
        String nodeId = config.path("nodeId").asText("");
        if (nodeId.isBlank()) {
            nodeId = training.path("nodeId").asText("");
        }
        if (!nodeId.isBlank() && !image.isBlank()) {
            JsonNode node = resourceClient.node(nodeId);
            if (node != null) {
                String vendor = node.path("vendor").asText("");
                String arch = node.path("env").path("arch").asText("");
                boolean arm = arch.toLowerCase().contains("arm") || arch.toLowerCase().contains("aarch64");
                boolean jetsonImage = image.toLowerCase().contains("jetson");
                boolean armImage = image.toLowerCase().contains("-arm64");
                if (jetsonImage && (!arm || !"nvidia".equalsIgnoreCase(vendor))) {
                    add(checks, "training-image-node", "镜像与节点", "BLOCK",
                            "Jetson 镜像不能运行在 " + vendor + "/" + arch + " 节点",
                            "/components");
                } else if (armImage && !arm) {
                    add(checks, "training-image-node", "镜像与节点", "BLOCK",
                            "arm64 训练镜像不能运行在 " + arch + " 节点", "/components");
                } else if (image.toLowerCase().contains("amd-") && !"amd".equalsIgnoreCase(vendor)) {
                    add(checks, "training-image-node", "镜像与节点", "WARN",
                            "AMD 训练镜像运行在 " + vendor + " 节点，可能不可用", "/components");
                } else {
                    add(checks, "training-image-node", "镜像与节点", "PASS",
                            image + " on " + arch, null);
                }
            }
        }
    }

    private void checkDataset(JsonNode dataset, List<Map<String, Object>> checks) {
        if (dataset == null) {
            add(checks, "dataset", "数据集", "BLOCK", "不存在或不可访问", "/datasets");
            return;
        }
        String status = dataset.path("status").asText("");
        String scan = dataset.path("scanStatus").asText("");
        if (!"available".equals(status)) {
            add(checks, "dataset", "数据集", "BLOCK", "status=" + status,
                    "/datasets/" + dataset.path("id").asText());
        } else if ("blocked".equals(scan)) {
            add(checks, "dataset", "数据集", "BLOCK", "scanStatus=blocked",
                    "/datasets/" + dataset.path("id").asText());
        } else if (!"ready".equals(scan) && !"warn".equals(scan)) {
            add(checks, "dataset", "数据集", "WARN", "scanStatus=" + (scan.isBlank() ? "unknown" : scan),
                    "/datasets/" + dataset.path("id").asText());
        } else {
            add(checks, "dataset", "数据集", "PASS", "scanStatus=" + scan, null);
        }
    }

    private void checkArtifact(JsonNode artifact, JsonNode base, List<Map<String, Object>> checks) {
        if (artifact == null) {
            add(checks, "artifact", "制品", "BLOCK", "不存在或不可访问", "/artifacts");
            return;
        }
        String status = artifact.path("status").asText("");
        if (!"registered".equals(status) && !"available".equals(status)) {
            add(checks, "artifact", "制品", "BLOCK", "status=" + status,
                    "/artifacts/" + artifact.path("id").asText());
            return;
        }
        String expected = base == null ? "" : base.path("id").asText("");
        String actual = artifact.path("baseModelId").asText("");
        if (!expected.isBlank() && !actual.isBlank() && !expected.equals(actual)) {
            add(checks, "artifact", "制品", "BLOCK",
                    "基模不匹配 expected=" + expected + " actual=" + actual,
                    "/artifacts/" + artifact.path("id").asText());
        } else {
            add(checks, "artifact", "制品", "PASS", "type=" + artifact.path("artifactType").asText(""),
                    null);
        }
    }

    private void checkRuntime(String key, String label, JsonNode nodes, List<Map<String, Object>> checks) {
        boolean online = nodes != null && nodes.isArray()
                && nodes.findValuesAsText("online").contains("true");
        add(checks, key, label, online ? "PASS" : "BLOCK",
                online ? "存在在线运行时" : "无在线运行时", "/components");
    }

    private void checkEngine(JsonNode caps, JsonNode artifact, String engine, List<Map<String, Object>> checks) {
        JsonNode engines = caps == null ? null : caps.path("engines");
        JsonNode hit = null;
        if (engines != null && engines.isArray()) {
            for (JsonNode item : engines) {
                if (engine.equals(item.path("engine").asText())) {
                    hit = item;
                    break;
                }
            }
        }
        if (hit == null || !hit.path("enabled").asBoolean(false)) {
            add(checks, "inference-engine", "推理引擎", "BLOCK", engine + " 不可用", "/components");
            return;
        }
        if ("adapter".equals(artifact == null ? "" : artifact.path("artifactType").asText())
                && !"vllm".equals(engine)) {
            add(checks, "inference-engine", "推理引擎", "BLOCK", "LoRA adapter 仅支持 vLLM", "/components");
        } else {
            add(checks, "inference-engine", "推理引擎", "PASS", engine, null);
        }
    }

    private void checkNode(JsonNode node, List<Map<String, Object>> checks) {
        if (node == null) {
            add(checks, "node", "计算节点", "BLOCK", "节点不存在或不可访问", "/components");
            return;
        }
        String status = node.path("status").asText("");
        long disk = node.path("env").path("diskFreeBytes").asLong(0);
        if (!"online".equals(status)) {
            add(checks, "node", "计算节点", "BLOCK", "status=" + status, "/components");
        } else if (disk > 0 && disk < 5L * 1024 * 1024 * 1024) {
            add(checks, "node", "计算节点", "WARN", "剩余磁盘 < 5GiB", "/components");
        } else {
            add(checks, "node", "计算节点", "PASS", "online", null);
        }
    }

    private void add(List<Map<String, Object>> checks, String key, String label,
                     String status, String message, String fixPath) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("label", label);
        row.put("status", status);
        row.put("message", message);
        row.put("fixPath", fixPath);
        checks.add(row);
    }

    private JsonNode readConfig(String json) {
        try {
            return json == null || json.isBlank() ? objectMapper.createObjectNode() : objectMapper.readTree(json);
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {  // noqa: BLE001
            return "[]";
        }
    }

    private static Long currentUserId() {
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null) {
            return null;
        }
        try {
            return Long.parseLong(context.getUserId());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
