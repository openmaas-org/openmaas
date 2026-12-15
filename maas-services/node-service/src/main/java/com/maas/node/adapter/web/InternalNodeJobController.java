/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.node.adapter.web.dto.NodeJobRequest;
import com.maas.node.adapter.web.dto.NodeJobControlRequest;
import com.maas.node.adapter.web.dto.NodeCandidateResponse;
import com.maas.node.app.service.NodeCommandService;
import com.maas.node.app.service.NodeRegistryService;
import com.maas.node.app.support.InternalTokenVerifier;
import com.maas.node.domain.entity.Node;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 节点作业内部接口（集群内网；网关不路由 /internal/**）。
 *
 * <p>分层：adapter/web。training-orchestration 直连：下发 run_job / 取消 stop（P3-3c）；
 * 需内部令牌（F1）；取消由调用方携带 nodeId（F3，避免内存映射丢失）。</p>
 */
@Tag(name = "节点作业-内部")
@RestController
@RequestMapping("/internal/node-jobs")
public class InternalNodeJobController {

    private static final Logger log = LoggerFactory.getLogger(InternalNodeJobController.class);

    private final NodeRegistryService registryService;
    @org.springframework.beans.factory.annotation.Value("${maas.node.image-builder.exclusive-min-nodes:3}")
    private int builderExclusiveMinNodes;
    @org.springframework.beans.factory.annotation.Value("${maas.node.image-builder.node-ids:}")
    private String builderNodeIds;
    @org.springframework.beans.factory.annotation.Value("${maas.node.registry-host:}")
    private String registryHost;
    private final NodeCommandService commandService;
    private final InternalTokenVerifier tokenVerifier;
    private final ObjectMapper objectMapper;

    public InternalNodeJobController(NodeRegistryService registryService,
                                     NodeCommandService commandService,
                                     InternalTokenVerifier tokenVerifier,
                                     ObjectMapper objectMapper) {
        this.registryService = registryService;
        this.commandService = commandService;
        this.tokenVerifier = tokenVerifier;
        this.objectMapper = objectMapper;
    }

    /**
     * 下发作业（run_job）。
     *
     * @param token   内部令牌
     * @param request 作业请求
     * @return 实际执行的节点 ID
     */
    @Operation(summary = "下发作业（内部）")
    @PostMapping
    public Result<String> start(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                @RequestBody NodeJobRequest request) {
        tokenVerifier.verify(token);
        Node node = resolveNode(request.nodeId());
        NodeJobRequest.Spec spec = request.spec();
        if (spec == null || spec.image() == null || spec.image().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "缺少作业镜像");
        }
        // 本地命名空间（maas/、public/）补全 registry 主机，供节点拉取
        String image = com.maas.node.app.support.ImageRefResolver.qualify(spec.image(), registryHost);
        // 资源按节点能力裁剪（避免请求超节点容量导致容器创建失败）
        WsPayloads.ComponentResources resources = clampResources(spec.resources(), node);
        WsPayloads.ComponentSpec componentSpec = new WsPayloads.ComponentSpec(
                request.jobId(), WsRuntimeType.MODEL_TRAINER.wireName(), "job-" + request.jobId(),
                image, spec.tag(),
                1, spec.env(), null, resources, spec.volumes(), "no", "INFO", spec.command(), false);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "run_job",
                request.jobId(), componentSpec, null, null, null, null, null, 300);
        commandService.recordAndSend(node.getTenantId(), node.getNodeId(), payload, "training");
        log.info("[NODE JOB] dispatch jobId={} nodeId={} image={}",
                request.jobId(), node.getNodeId(), image);
        return Result.ok(node.getNodeId());
    }

    /**
     * 取消作业（stop）。
     *
     * @param token   内部令牌
     * @param jobId   任务 ID
     * @param body    取消请求（含 nodeId）
     * @return 空结果
     */
    @Operation(summary = "取消作业（内部）")
    @PostMapping("/{jobId}/cancel")
    public Result<Void> cancel(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                               @PathVariable String jobId,
                               @RequestBody(required = false) NodeJobRequest request) {
        tokenVerifier.verify(token);
        String nodeId = request == null ? null : request.nodeId();
        if (nodeId == null || nodeId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "缺少 nodeId，无法定位作业节点");
        }
        Node node = registryService.require(nodeId);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "stop",
                jobId, null, null, null, null, null, null, 60);
        commandService.recordAndSend(node.getTenantId(), node.getNodeId(), payload, "training");
        log.info("[NODE JOB] cancel jobId={} nodeId={}", jobId, node.getNodeId());
        return Result.ok();
    }

    /**
     * 运行中作业控制（就地冻结 / 学习率覆盖）：向作业容器写控制文件。
     *
     * @param token   内部令牌
     * @param jobId   任务 ID（=容器 componentId）
     * @param request 控制请求
     * @return 空结果
     */
    @Operation(summary = "作业控制（内部）", description = "就地冻结 / 学习率覆盖：写作业容器控制文件")
    @PostMapping("/{jobId}/control")
    public Result<Void> control(@RequestHeader(value = "X-Internal-Token", required = false) String token,
                                @PathVariable String jobId,
                                @RequestBody NodeJobControlRequest request) {
        tokenVerifier.verify(token);
        String nodeId = request.nodeId();
        if (nodeId == null || nodeId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "缺少 nodeId");
        }
        String cmd = buildControlCommand(request);
        Node node = registryService.require(nodeId);
        var query = objectMapper.createObjectNode();
        query.put("cmd", cmd);
        WsPayloads.NodeCmd payload = new WsPayloads.NodeCmd(IdWorker.getIdStr(), "exec",
                jobId, null, null, null, null, null, query, 20);
        commandService.recordAndSend(node.getTenantId(), node.getNodeId(), payload, "training");
        log.info("[NODE JOB] control jobId={} nodeId={} target={}", jobId, node.getNodeId(), request.target());
        return Result.ok();
    }

    /** 构造受控 shell（仅写控制文件，不接受任意命令）。 */
    private String buildControlCommand(NodeJobControlRequest request) {
        String dir = "/tmp/maas-train";
        String target = request.target() == null ? "" : request.target();
        if ("freeze".equals(target)) {
            String mark = Boolean.TRUE.equals(request.paused()) ? "paused" : "resume";
            return "sh -c 'mkdir -p " + dir + " && printf %s " + mark + " > " + dir + "/control.json'";
        }
        if ("save_checkpoint".equals(target)) {
            return "sh -c 'mkdir -p " + dir + " && printf 1 > " + dir + "/save_checkpoint'";
        }
        if ("hp".equals(target)) {
            Double lr = request.lr();
            if (lr == null || lr < 0 || !Double.isFinite(lr)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "学习率非法");
            }
            return "sh -c 'mkdir -p " + dir + " && printf %s " + lr + " > " + dir + "/hp_override.json'";
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "未知控制类型: " + target);
    }

    @Operation(summary = "builder 候选节点（内部）", description = "独占（节点多）/混部（节点少）策略：返回可用构建节点")
    @GetMapping("/builder-candidates")
    public Result<java.util.List<NodeCandidateResponse>> builderCandidates(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") int count) {
        tokenVerifier.verify(token);
        java.util.List<Node> online = registryService.listAll().stream()
                .filter(n -> Node.STATUS_ONLINE.equals(n.getStatus())).toList();
        boolean exclusive = online.size() >= builderExclusiveMinNodes && !builderNodeIds.isBlank();
        java.util.Set<String> allow = java.util.Arrays.stream(builderNodeIds.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toSet());
        java.util.List<NodeCandidateResponse> list = online.stream()
                .filter(n -> !exclusive || allow.contains(n.getNodeId()))
                .limit(Math.max(1, count))
                .map(this::toCandidate)
                .toList();
        return Result.ok(list);
    }

    @Operation(summary = "候选在线节点（内部）", description = "多机训练编排：返回在线节点及可达地址")
    @GetMapping("/candidates")
    public Result<java.util.List<NodeCandidateResponse>> candidates(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") int count) {
        tokenVerifier.verify(token);
        int limit = Math.max(1, count);
        java.util.List<NodeCandidateResponse> list = registryService.listAll().stream()
                .filter(n -> Node.STATUS_ONLINE.equals(n.getStatus()))
                .limit(limit)
                .map(this::toCandidate)
                .toList();
        return Result.ok(list);
    }

    /** 组装候选节点（含算力：CPU 核数/内存、加速器数量/型号/显存；能力缺失则置空）。 */
    private NodeCandidateResponse toCandidate(Node n) {
        Integer cores = null;
        Long memMiB = null;
        Integer gpuCount = null;
        String gpuModel = null;
        Long gpuMemMiB = null;
        Long memFreeMiB = null;
        Long diskFreeMiB = null;
        try {
            JsonNode env = objectMapper.readTree(n.getEnvJson() == null ? "{}" : n.getEnvJson());
            if (env.path("memFreeBytes").isNumber()) {
                memFreeMiB = env.path("memFreeBytes").asLong() / (1024L * 1024L);
            }
            if (env.path("diskFreeBytes").isNumber()) {
                diskFreeMiB = env.path("diskFreeBytes").asLong() / (1024L * 1024L);
            }
            JsonNode cap = objectMapper.readTree(n.getCapabilityJson());
            JsonNode cpu = cap.path("cpu");
            if (cpu.path("cores_logical").isNumber()) {
                cores = cpu.path("cores_logical").asInt();
            }
            if (cpu.path("memory_total_bytes").isNumber()) {
                memMiB = cpu.path("memory_total_bytes").asLong() / (1024L * 1024L);
            }
            JsonNode acc = cap.path("accelerators");
            if (acc.isArray() && acc.size() > 0) {
                gpuCount = acc.size();
                JsonNode first = acc.get(0);
                gpuModel = first.path("model").asText(null);
                if (first.path("memory_total_bytes").isNumber()) {
                    gpuMemMiB = first.path("memory_total_bytes").asLong() / (1024L * 1024L);
                }
            }
        } catch (Exception ex) {  // noqa: BLE001 - 能力缺失/非法不影响候选返回
            log.debug("[NODE CANDIDATE] capability parse failed node={}: {}", n.getNodeId(), ex.getMessage());
        }
        String addr = n.getIpAddress() != null && !n.getIpAddress().isBlank()
                ? n.getIpAddress() : n.getHostname();
        return new NodeCandidateResponse(n.getNodeId(), addr, n.getVendor(), archOf(n),
                cores, memMiB, gpuCount, gpuModel, gpuMemMiB, memFreeMiB, diskFreeMiB);
    }

    /** 资源按节点能力裁剪：cpu ≤ 逻辑核数；memory(MiB) ≤ 内存总量（避免容器创建失败）。 */
    private WsPayloads.ComponentResources clampResources(WsPayloads.ComponentResources req, Node node) {
        if (req == null) {
            return null;
        }
        Double cpu = req.cpu();
        Long mem = req.memory();
        try {
            JsonNode cap = objectMapper.readTree(node.getCapabilityJson());
            long cores = cap.path("cpu").path("cores_logical").asLong(0);
            long memMiB = cap.path("cpu").path("memory_total_bytes").asLong(0) / (1024L * 1024L);
            if (cpu != null && cores > 0 && cpu > cores) {
                log.warn("[NODE JOB] clamp cpu {} -> {} node={}", cpu, cores, node.getNodeId());
                cpu = (double) cores;
            }
            if (mem != null && memMiB > 0 && mem > memMiB) {
                log.warn("[NODE JOB] clamp memory(MiB) {} -> {} node={}", mem, memMiB, node.getNodeId());
                mem = memMiB;
            }
        } catch (Exception ex) {  // noqa: BLE001 - 能力缺失则不裁剪
            log.warn("[NODE JOB] capacity read failed node={}: {}", node.getNodeId(), ex.getMessage());
        }
        return new WsPayloads.ComponentResources(cpu, mem, req.gpuCount(), req.gpuIndexes());
    }

    /** 节点架构（env.arch，规范化）。 */
    private String archOf(Node n) {
        try {
            String arch = objectMapper.readTree(n.getEnvJson() == null ? "{}" : n.getEnvJson()).path("arch").asText(null);
            return com.maas.node.app.support.NodeArch.normalize(arch);
        } catch (Exception ex) {  // noqa: BLE001
            return "";
        }
    }

    /** 指定节点或首个在线节点。 */
    private Node resolveNode(String nodeId) {
        if (nodeId != null && !nodeId.isBlank()) {
            return registryService.require(nodeId);
        }
        return registryService.listAll().stream()
                .filter(n -> Node.STATUS_ONLINE.equals(n.getStatus()))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "无在线节点可运行作业"));
    }
}
