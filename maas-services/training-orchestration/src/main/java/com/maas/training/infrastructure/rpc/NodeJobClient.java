/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.entity.TrainingJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * 节点作业客户端（P3-3c）：经 node-service 内部接口把作业下发到 node-agent（run_job）。
 *
 * <p>分层：infrastructure/rpc。容器化模式下替代 WS runtime 下发路径。</p>
 */
@Component
public class NodeJobClient {

    private static final Logger log = LoggerFactory.getLogger(NodeJobClient.class);


    private final RestClient client;
    private final boolean containerized;
    private final String jobImage;
    private final String nodeId;
    private final String internalToken;
    private final ObjectMapper objectMapper;

    public NodeJobClient(
            @Value("${maas.training.node-service-url:http://node-service:8091}") String baseUrl,
            @Value("${maas.training.containerized:false}") boolean containerized,
            @Value("${maas.training.job-image:maas/model-trainer:0.1.0}") String jobImage,
            @Value("${maas.training.node-id:}") String nodeId,
            @Value("${maas.internal-token:}") String internalToken,
            ObjectMapper objectMapper) {
        this.client = RestClient.builder().baseUrl(baseUrl).build();
        this.containerized = containerized;
        this.jobImage = jobImage;
        this.nodeId = nodeId;
        this.internalToken = internalToken;
        this.objectMapper = objectMapper;
    }

    /** 是否启用容器化作业下发。 */
    public boolean containerized() {
        return containerized;
    }

    /**
     * 下发作业（run_job）。
     *
     * @param job 训练任务
     */
    public String start(TrainingJob job, Map<String, Object> spec) {
        return startOn(job, spec, nodeId == null || nodeId.isBlank() ? null : nodeId);
    }

    /**
     * 在指定节点下发作业（多机编排按 rank 逐节点下发）。
     *
     * @param job    训练任务
     * @param spec   作业规格
     * @param target 目标节点（空=node-service 自动选首个在线）
     * @return 实际执行节点 ID
     */
    public String startOn(TrainingJob job, Map<String, Object> spec, String target) {
        log.info("[TRAIN DISPATCH] spec jobId={} node={} command={}", job.getId(), target, spec.get("command"));
        Map<String, Object> body = target == null || target.isBlank()
                ? Map.of("jobId", String.valueOf(job.getId()), "spec", spec)
                : Map.of("jobId", String.valueOf(job.getId()), "nodeId", target, "spec", spec);
        try {
            String response = client.post().uri("/internal/node-jobs")
                    .header("X-Internal-Token", internalToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            String assigned = parseNodeId(response);
            log.info("[TRAIN DISPATCH] containerized jobId={} nodeId={} image={}",
                    job.getId(), assigned, jobImage);
            return assigned;
        } catch (Exception ex) {  // noqa: BLE001 - 下发失败置失败
            log.warn("[TRAIN DISPATCH] containerized start failed jobId={}: {}", job.getId(), ex.getMessage());
            throw ex;
        }
    }

    /** 解析 Result.data（nodeId）。 */
    private String parseNodeId(String response) {
        try {
            JsonNode root = objectMapper.readTree(response);
            return root.path("data").asText(null);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /**
     * 取消作业（stop）。
     *
     * @param jobId 任务 ID
     */
    public void cancel(Long jobId, String nodeIds) {
        if (nodeIds == null || nodeIds.isBlank()) {
            log.warn("[TRAIN DISPATCH] cancel skipped (no nodeId) jobId={}", jobId);
            return;
        }
        for (String target : nodeIds.split(",")) {   // 多机：逐节点取消
            String node = target.trim();
            if (node.isEmpty()) {
                continue;
            }
            try {
                client.post().uri("/internal/node-jobs/{id}/cancel", jobId)
                        .header("X-Internal-Token", internalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("nodeId", node))
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception ex) {  // noqa: BLE001 - 取消尽力而为
                log.warn("[TRAIN DISPATCH] containerized cancel failed jobId={} node={}: {}", jobId, node, ex.getMessage());
            }
        }
    }

    /**
     * 运行中作业控制（就地冻结 / 学习率覆盖）：逐节点写控制文件。
     *
     * @param jobId    任务 ID
     * @param nodeIds  逗号分隔节点 ID（多机逐节点）
     * @param target   控制类型 freeze|hp
     * @param paused   冻结开关（target=freeze）
     * @param lr       学习率（target=hp）
     */
    public void control(Long jobId, String nodeIds, String target, Boolean paused, Double lr) {
        if (nodeIds == null || nodeIds.isBlank()) {
            log.warn("[TRAIN DISPATCH] control skipped (no nodeId) jobId={}", jobId);
            return;
        }
        for (String node : nodeIds.split(",")) {
            String target0 = node.trim();
            if (target0.isEmpty()) {
                continue;
            }
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("nodeId", target0);
            body.put("target", target);
            if (paused != null) {
                body.put("paused", paused);
            }
            if (lr != null) {
                body.put("lr", lr);
            }
            try {
                client.post().uri("/internal/node-jobs/{id}/control", jobId)
                        .header("X-Internal-Token", internalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception ex) {  // noqa: BLE001 - 控制尽力而为
                log.warn("[TRAIN DISPATCH] control failed jobId={} node={} target={}: {}",
                        jobId, target0, target, ex.getMessage());
            }
        }
    }

    /** 查询节点 vendor（用于镜像适配）。 */
    public String vendorOf(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return "";
        }
        for (NodeCandidate c : candidates(200)) {
            if (nodeId.equals(c.nodeId())) {
                return c.vendor() == null ? "" : c.vendor();
            }
        }
        return "";
    }

    /** 候选节点（多机编排）。 */
    public record NodeCandidate(String nodeId, String address, String vendor, String architecture,
                                Integer cpuCores, Long memoryMiB, Long memFreeMiB, Long diskFreeMiB) {
        /** 兼容旧调用：仅基础字段。 */
        public NodeCandidate(String nodeId, String address, String vendor, String architecture) {
            this(nodeId, address, vendor, architecture, null, null, null, null);
        }
    }

    /**
     * 查询候选在线节点。
     *
     * @param count 需要数量
     * @return 候选节点列表（可能不足）
     */
    /** 节点架构（amd64/arm64；未知为空）。 */
    public String archOf(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return "";
        }
        for (NodeCandidate c : candidates(200)) {
            if (nodeId.equals(c.nodeId())) {
                return c.architecture() == null ? "" : c.architecture();
            }
        }
        return "";
    }

    /** 可选数值解析：兼容 Long 序列化为字符串。 */
    private static Long optionalLong(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.asLong();
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            try {
                return Long.parseLong(node.asText().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /** 可选整数解析：兼容数字字符串。 */
    private static Integer optionalInt(JsonNode node) {
        Long value = optionalLong(node);
        return value == null ? null : value.intValue();
    }

    /**
     * 查询节点容量/可用资源快照。
     *
     * @param nodeId 节点 ID
     * @return 容量；节点不存在或未上报时返回 null
     */
    public NodeCapacity capacityOf(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return null;
        }
        for (NodeCandidate c : candidates(200)) {
            if (nodeId.equals(c.nodeId())) {
                return new NodeCapacity(c.nodeId(), c.cpuCores(), c.memoryMiB(),
                        c.memFreeMiB(), c.diskFreeMiB());
            }
        }
        return null;
    }

    /**
     * 节点容量快照。
     *
     * @param nodeId     节点 ID
     * @param cpuCores   逻辑核数
     * @param memoryMiB  内存总量（MiB）
     * @param memFreeMiB 可用内存（MiB，心跳）
     * @param diskFreeMiB 可用磁盘（MiB，心跳）
     */
    public record NodeCapacity(String nodeId, Integer cpuCores, Long memoryMiB,
                               Long memFreeMiB, Long diskFreeMiB) {
    }

    public List<NodeCandidate> candidates(int count) {
        return candidates(count, null);
    }

    /**
     * 查询候选在线节点（可按厂商偏好过滤；无匹配时回退全部）。
     *
     * @param count  需要数量
     * @param vendor 厂商偏好（nvidia/amd/intel，可空）
     * @return 候选节点列表
     */
    public List<NodeCandidate> candidates(int count, String vendor) {
        try {
            String response = client.get().uri("/internal/node-jobs/candidates?count={count}", Math.max(1, count))
                    .header("X-Internal-Token", internalToken)
                    .retrieve()
                    .body(String.class);
            JsonNode data = objectMapper.readTree(response).path("data");
            List<NodeCandidate> list = new java.util.ArrayList<>();
            data.forEach(n -> list.add(new NodeCandidate(n.path("nodeId").asText(), n.path("address").asText(),
                    n.path("vendor").asText(""), n.path("architecture").asText(""),
                    optionalInt(n.path("cpuCores")), optionalLong(n.path("memoryMiB")),
                    optionalLong(n.path("memFreeMiB")), optionalLong(n.path("diskFreeMiB")))));
            if (vendor != null && !vendor.isBlank()) {
                List<NodeCandidate> matched = list.stream()
                        .filter(c -> vendor.equalsIgnoreCase(c.vendor()))
                        .toList();
                if (!matched.isEmpty()) {
                    return matched;
                }
            }
            return list;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[TRAIN DISPATCH] candidates query failed: {}", ex.getMessage());
            return List.of();
        }
    }
}
