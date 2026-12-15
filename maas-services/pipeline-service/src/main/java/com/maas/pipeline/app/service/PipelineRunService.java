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
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.pipeline.adapter.web.dto.PipelineRunCreateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunQueryRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunResponse;
import com.maas.pipeline.adapter.web.dto.PipelinePreflightResponse;
import com.maas.pipeline.adapter.web.dto.PipelineResourceRef;
import com.maas.pipeline.adapter.web.dto.PipelineRunStartRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunUpdateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineStageResponse;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.repository.PipelineRunRepository;
import com.maas.pipeline.domain.repository.PipelineStageRepository;
import com.maas.pipeline.domain.vo.PipelinePathType;
import com.maas.pipeline.domain.vo.PipelineRunQuery;
import com.maas.pipeline.domain.vo.PipelineRunStatus;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import com.maas.pipeline.domain.vo.PipelineStageStatus;
import com.maas.pipeline.domain.vo.PreflightStatus;
import com.maas.pipeline.domain.vo.PipelineEventType;
import com.maas.pipeline.infrastructure.rpc.PipelineAuditClient;
import com.maas.pipeline.domain.repository.PipelineApprovalRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 流水线运行应用服务。
 *
 * <p>分层：app。负责运行生命周期、路径校验和资源前置条件。</p>
 */
@Service
public class PipelineRunService {

    private final PipelineRunRepository runRepository;
    private final PipelineStageRepository stageRepository;
    private final ObjectMapper objectMapper;
    private final PipelineEventService eventService;
    private final PipelineAuditClient auditClient;
    private final com.maas.pipeline.app.port.PipelineCommandClient commandClient;
    private final com.maas.pipeline.app.port.PipelineResourceClient resourceClient;
    private final PipelineApprovalRepository approvalRepository;
    private final PipelinePreflightService preflightService;
    private final PipelineCostService costService;
    private final boolean approvalEnabled;
    private final Map<String, CachedResources> resourceCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    public PipelineRunService(PipelineRunRepository runRepository,
                              PipelineStageRepository stageRepository,
                              ObjectMapper objectMapper,
                              PipelineEventService eventService,
                              PipelineAuditClient auditClient,
                              com.maas.pipeline.app.port.PipelineCommandClient commandClient,
                              com.maas.pipeline.app.port.PipelineResourceClient resourceClient,
                              PipelineApprovalRepository approvalRepository,
                              PipelinePreflightService preflightService,
                              PipelineCostService costService,
                              @Value("${maas.pipeline.approval.enabled:false}") boolean approvalEnabled) {
        this.runRepository = runRepository;
        this.stageRepository = stageRepository;
        this.objectMapper = objectMapper;
        this.eventService = eventService;
        this.auditClient = auditClient;
        this.commandClient = commandClient;
        this.resourceClient = resourceClient;
        this.approvalRepository = approvalRepository;
        this.preflightService = preflightService;
        this.costService = costService;
        this.approvalEnabled = approvalEnabled;
    }

    /**
     * 创建草稿运行。
     *
     * @param request 请求
     * @return 运行详情
     */
    @Transactional
    public PipelineRunResponse create(PipelineRunCreateRequest request) {
        PipelinePathType pathType = parsePath(request.pathType());
        validateResources(pathType, request);
        validateNodePermission(request.nodeId());
        PipelineRun run = new PipelineRun();
        run.setTenantId(TenantContext.getTenantId());
        run.setRunId("pr-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        run.setName(blankToNull(request.name()) == null
                ? autoName(pathType) : request.name().trim());
        run.setPathType(pathType);
        run.setTemplateKey(blankToNull(request.templateKey()));
        run.setStatus(PipelineRunStatus.DRAFT);
        run.setBaseModelId(request.baseModelId());
        run.setDatasetId(request.datasetId());
        run.setArtifactId(request.artifactId());
        run.setCreatedBy(currentUserId());
        run.setRetryCount(0);
        run.setMaxRetry(3);
        run.setLeaseAttempt(0);
        run.setMaxLeaseAttempts(10);
        int priority = request.priority() == null ? 0 : request.priority();
        run.setPriority(Math.max(0, Math.min(100, priority)));
        run.setAvailableAt(OffsetDateTime.now());
        run.setConfigJson(configJson(request));
        run.setDepartmentId(blankToNull(request.departmentId()));
        run.setProjectId(blankToNull(request.projectId()));
        run.setApprovalStatus(Boolean.TRUE.equals(request.requiresApproval()) ? "PENDING" : "NOT_REQUIRED");
        run.setApprovalRequired(Boolean.TRUE.equals(request.requiresApproval()) ? 1 : 0);
        run.setApprovalLevel(Boolean.TRUE.equals(request.requiresApproval()) ? 1 : 0);
        run.setApprovalTotalLevels(Boolean.TRUE.equals(request.requiresApproval()) ? 1 : 0);
        run.setApprovalLevelsJson(Boolean.TRUE.equals(request.requiresApproval())
                ? "[{\"role\":null,\"count\":1}]" : null);
        run.setCostEstimateJson(estimateJson());
        applyApprovalRule(run);
        PipelineRun saved = runRepository.save(run);
        createStages(saved);
        eventService.append(saved.getRunId(), null, PipelineEventType.RUN_CREATED,
                Map.of("pathType", saved.getPathType().wire()), actor());
        auditClient.record("create", saved.getRunId(), Map.of("pathType", saved.getPathType().wire()));
        return toResponse(saved, stageRepository.listByRunId(saved.getRunId()));
    }

    /**
     * 校验创建运行参数，不产生运行记录（供触发器保存前校验）。
     *
     * @param request 创建参数
     */
    public void validate(PipelineRunCreateRequest request) {
        PipelinePathType pathType = parsePath(request.pathType());
        validateResources(pathType, request);
        validateNodePermission(request.nodeId());
    }

    /**
     * 查询详情。
     *
     * @param runId 运行 ID
     * @return 详情
     */
    public PipelineRunResponse detail(String runId) {
        PipelineRun run = requireRun(runId);
        if (run.getStatus().isTerminal() && run.getCostActualJson() != null
                && !run.getCostActualJson().contains("billableDurationMs")) {
            costService.applyActual(run, false);
            runRepository.update(run);
        }
        List<PipelineStage> stages = stageRepository.listByRunId(runId);
        return toResponse(run, stages, resourceRefs(run, stages));
    }

    /**
     * 分页查询。
     *
     * @param request 查询条件
     * @return 分页
     */
    public PageResult<PipelineRunResponse> page(PipelineRunQueryRequest request) {
        PipelineRunQuery query = new PipelineRunQuery(
                blankToNull(request.keyword()),
                blankToNull(request.status()) == null ? null : PipelineRunStatus.fromWire(request.status()),
                blankToNull(request.pathType()) == null ? null : PipelinePathType.fromWire(request.pathType()),
                parseTime(request.createdFrom()), parseTime(request.createdTo()), request.createdBy());
        long page = request.page() == null ? 1 : request.page();
        long size = request.size() == null ? 20 : request.size();
        PageResult<PipelineRun> result = runRepository.page(query, page, size);
        return PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(run -> toResponse(run, null)).toList());
    }

    /**
     * 最近成功运行基线（耗时/成本）。
     *
     * @param limit 最近条数
     * @return 基线
     */
    public Map<String, Object> baseline(int limit) {
        return baseline(limit, true);
    }

    private Map<String, Object> baseline(int limit, boolean includeServing) {
        int size = Math.max(1, Math.min(100, limit));
        PageResult<PipelineRun> page = runRepository.page(
                new PipelineRunQuery(null, PipelineRunStatus.SUCCEEDED, null, null, null, null), 1, size);
        double totalDuration = 0;
        double totalCost = 0;
        double totalTtft = 0;
        double totalTtftP95 = 0;
        double totalThroughput = 0;
        int durationCount = 0;
        int costCount = 0;
        int ttftCount = 0;
        int throughputCount = 0;
        for (PipelineRun run : page.records()) {
            if (run.getStartedAt() != null && run.getFinishedAt() != null) {
                long ms = java.time.Duration.between(run.getStartedAt(), run.getFinishedAt()).toMillis();
                if (ms >= 0) {
                    totalDuration += ms;
                    durationCount++;
                }
            }
            Double cost = costTotal(run);
            if (cost != null) {
                totalCost += cost;
                costCount++;
            }
            if (includeServing && run.getEndpointId() != null) {
                JsonNode stats = commandClient.inferenceStats(run.getEndpointId());
                if (stats != null) {
                    if (stats.path("p50TtftMs").asLong(0) > 0) {
                        totalTtft += stats.path("p50TtftMs").asLong();
                        totalTtftP95 += stats.path("p95TtftMs").asLong();
                        ttftCount++;
                    }
                    if (stats.path("tokensPerSecond").asDouble(0) > 0) {
                        totalThroughput += stats.path("tokensPerSecond").asDouble();
                        throughputCount++;
                    }
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("runs", page.total());
        out.put("chat", Map.of(
                "avgFirstTokenMs", ttftCount == 0 ? 0 : Math.round(totalTtft / ttftCount),
                "p50FirstTokenMs", ttftCount == 0 ? 0 : Math.round(totalTtft / ttftCount),
                "p95FirstTokenMs", ttftCount == 0 ? 0 : Math.round(totalTtftP95 / ttftCount)));
        out.put("serving", Map.of("avgTokensPerSecond", throughputCount == 0 ? 0
                : Math.round(totalThroughput / throughputCount * 100.0) / 100.0));
        out.put("training", Map.of("avgDurationMs", durationCount == 0 ? 0
                : Math.round(totalDuration / durationCount)));
        out.put("cost", Map.of("avgTotalCny", costCount == 0 ? 0
                : Math.round(totalCost / costCount * 100.0) / 100.0));
        return out;
    }

    private Double costTotal(PipelineRun run) {
        String json = run.getCostActualJson() == null ? run.getCostEstimateJson() : run.getCostActualJson();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return node.hasNonNull("totalCny") ? node.path("totalCny").asDouble() : null;
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /**
     * 查询运行资源视图。
     *
     * @param runId 运行 ID
     * @return 节点/GPU 资源
     */
    public Map<String, Object> resources(String runId) {
        requireRun(runId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nodes", commandClientResourceNodes());
        out.put("gpus", commandClientGpuLatest());
        out.put("usage", commandClientGpuUsage());
        Map<String, Object> allocationResult = runAllocations(runId);
        out.put("allocations", allocationResult.get("rows"));
        out.put("allocationMode", allocationResult.get("mode"));
        out.put("generatedAt", OffsetDateTime.now().toString());
        return out;
    }

    private Map<String, Object> runAllocations(String runId) {
        JsonNode page = resourceClient.gpuAllocations();
        JsonNode records = page == null ? null : page.path("records");
        Map<String, Object> out = new LinkedHashMap<>();
        if (records == null || !records.isArray()) {
            out.put("rows", List.of());
            out.put("mode", "NONE");
            return out;
        }
        // 协议：训练任务 ID / 推理端点 ID 作为 GPU 分配 taskId。
        java.util.Set<String> sourceIds = new java.util.HashSet<>();
        for (PipelineStage stage : stageRepository.listByRunId(runId)) {
            if (stage.getSourceId() != null) {
                sourceIds.add(String.valueOf(stage.getSourceId()));
            }
        }
        List<JsonNode> matched = new java.util.ArrayList<>();
        for (JsonNode row : records) {
            if ("running".equalsIgnoreCase(row.path("status").asText())
                    && sourceIds.contains(row.path("taskId").asText(""))) {
                matched.add(row);
            }
        }
        out.put("rows", matched);
        out.put("mode", matched.isEmpty() ? "NONE" : "STRICT_TASK_ID");
        return out;
    }

    private JsonNode commandClientResourceNodes() {
        return resourceClient.nodes();
    }

    private JsonNode commandClientGpuLatest() {
        return resourceClient.gpuLatest();
    }

    private JsonNode commandClientGpuUsage() {
        return resourceClient.gpuUsage();
    }

    /**
     * 更新草稿名称。
     *
     * @param runId 运行 ID
     * @param request 请求
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse update(String runId, PipelineRunUpdateRequest request) {
        PipelineRun run = requireRun(runId);
        if (run.getStatus() != PipelineRunStatus.DRAFT) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅草稿运行可修改名称");
        }
        run.setName(request.name().trim());
        runRepository.update(run);
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /**
     * 启动运行。
     *
     * @param runId 运行 ID
     * @param request 启动请求
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse start(String runId, PipelineRunStartRequest request) {
        PipelineRun run = requireRun(runId);
        if (!run.canStart()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "预检未通过或未完成，不能启动");
        }
        if (run.getPreflightStatus() == PreflightStatus.BLOCK) {
            throw new BizException(ErrorCode.INVALID_PARAM, "预检存在阻断项，不能启动");
        }
        if (!request.preflightSnapshotId().equals(run.getPreflightSnapshotId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "预检快照已变化，请重新预检");
        }
        if ("PENDING".equals(run.getApprovalStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "运行等待审批，审批通过后才能启动");
        }
        if ("REJECTED".equals(run.getApprovalStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "运行审批已驳回");
        }
        run.markQueued();
        runRepository.update(run);
        eventService.append(runId, null, PipelineEventType.RUN_QUEUED,
                Map.of("snapshotId", run.getPreflightSnapshotId()), actor());
        auditClient.record("start", runId, Map.of("snapshotId", run.getPreflightSnapshotId()));
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /**
     * 审批通过。
     *
     * @param runId 运行 ID
     * @param note 备注
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse approve(String runId, String note) {
        PipelineRun run = requireRun(runId);
        if (!"PENDING".equals(run.getApprovalStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "运行不在待审批状态");
        }
        Long approver = currentUserId();
        int level = Math.max(1, run.getApprovalLevel());
        if (approver == null || approvalRepository.hasDecision(runId, level, approver)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "当前用户已审批或无法识别");
        }
        String requiredRole = levelRole(run, level);
        UserContext context = UserContext.get();
        if (requiredRole != null && !requiredRole.isBlank() && !UserContext.isPlatformAdmin()
                && (context == null || !requiredRole.equalsIgnoreCase(context.getRole()))) {
            throw new BizException(ErrorCode.FORBIDDEN, "当前用户不是该审批层级角色: " + requiredRole);
        }
        approvalRepository.approve(runId, level, approver, "APPROVED", note);
        int approved = approvalRepository.countApproved(runId, level);
        int required = Math.max(1, run.getApprovalRequired());
        run.setApprovalApproved(approved);
        run.setApprovedBy(approver);
        run.setApprovedAt(OffsetDateTime.now());
        run.setApprovalNote(blankToNull(note));
        if (approved >= required) {
            int total = Math.max(1, run.getApprovalTotalLevels());
            if (level >= total) {
                run.setApprovalStatus("APPROVED");
            } else {
                int next = level + 1;
                run.setApprovalLevel(next);
                run.setApprovalRequired(levelCount(run, next));
                run.setApprovalApproved(0);
            }
        }
        runRepository.update(run);
        auditClient.record("approve", runId, Map.of("note", note == null ? "" : note,
                "approved", approved, "required", required));
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /**
     * 审批驳回。
     *
     * @param runId 运行 ID
     * @param note 备注
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse reject(String runId, String note) {
        PipelineRun run = requireRun(runId);
        if (!"PENDING".equals(run.getApprovalStatus())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "运行不在待审批状态");
        }
        run.setApprovalStatus("REJECTED");
        run.setApprovalNote(blankToNull(note));
        run.setApprovedBy(currentUserId());
        run.setApprovedAt(OffsetDateTime.now());
        approvalRepository.approve(runId, Math.max(1, run.getApprovalLevel()),
                currentUserId(), "REJECTED", note);
        runRepository.update(run);
        auditClient.record("reject", runId, Map.of("note", note == null ? "" : note));
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /**
     * 取消运行。
     *
     * @param runId 运行 ID
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse cancel(String runId) {
        PipelineRun run = requireRun(runId);
        if (run.getStatus().isTerminal()) {
            return toResponse(run, stageRepository.listByRunId(runId));
        }
        if (run.getStatus() == PipelineRunStatus.RUNNING) {
            run.requestCancel();
            runRepository.update(run);
            return toResponse(run, stageRepository.listByRunId(runId));
        }
        for (PipelineStage stage : stageRepository.listByRunId(runId)) {
            if (stage.getStatus() == PipelineStageStatus.PENDING
                    || stage.getStatus() == PipelineStageStatus.RUNNING) {
                stage.cancel();
                stageRepository.update(stage);
            }
        }
        run.markCancelled();
        runRepository.update(run);
        eventService.append(runId, null, PipelineEventType.RUN_CANCELLED, Map.of(), actor());
        auditClient.record("cancel", runId, Map.of());
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /**
     * 从失败阶段重试。
     *
     * @param runId 运行 ID
     * @return 详情
     */
    @Transactional
    public PipelineRunResponse retry(String runId) {
        PipelineRun run = requireRun(runId);
        if (run.getStatus() != PipelineRunStatus.FAILED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅失败运行可重试");
        }
        if (run.getRetryCount() >= run.getMaxRetry()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "重试次数已用完，请使用“重新运行”创建新运行");
        }
        List<PipelineStage> stages = stageRepository.listByRunId(runId);
        PipelineStage failed = stages.stream()
                .filter(s -> s.getStatus() == PipelineStageStatus.FAILED)
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "没有可重试的失败阶段"));
        for (PipelineStage stage : stages) {
            if (stage.getStageOrder() >= failed.getStageOrder()
                    && stage.getStatus() == PipelineStageStatus.FAILED) {
                stage.resetForRetry();
                stageRepository.update(stage);
            }
        }
        run.setRetryCount(run.getRetryCount() + 1);
        run.setCurrentStage(failed.getStageKey().wire());
        run.markQueued();
        runRepository.update(run);
        eventService.append(runId, failed.getStageKey().wire(), PipelineEventType.RUN_RETRY_REQUESTED,
                Map.of("retryCount", run.getRetryCount()), actor());
        eventService.append(runId, null, PipelineEventType.RUN_QUEUED,
                Map.of("snapshotId", run.getPreflightSnapshotId()), actor());
        auditClient.record("retry", runId, Map.of("retryCount", run.getRetryCount()));
        return toResponse(run, stageRepository.listByRunId(runId));
    }

    /** 复制原运行配置创建新运行，并自动预检；不受原运行重试次数限制。 */
    @Transactional
    public PipelineRunResponse rerun(String runId) {
        PipelineRun source = requireRun(runId);
        JsonNode config = readConfig(source.getConfigJson());
        String name = source.getName() + "-rerun";
        if (name.length() > 128) {
            name = name.substring(0, 128);
        }
        PipelineRunCreateRequest request = new PipelineRunCreateRequest(
                name, source.getPathType().wire(), source.getTemplateKey(),
                source.getBaseModelId(), source.getDatasetId(), source.getArtifactId(),
                config.hasNonNull("evalSetId") ? config.path("evalSetId").asLong() : null,
                config.path("engine").asText("vllm"), config.path("nodeId").asText(null),
                source.getDepartmentId(), source.getProjectId(), source.getPriority(),
                false, map(config.get("training")), map(config.get("deploy")),
                map(config.get("evaluation")));
        PipelineRunResponse created = create(request);
        PipelinePreflightResponse preflight = preflightService.check(created.runId());
        return detail(created.runId());
    }

    private JsonNode readConfig(String json) {
        try {
            return json == null || json.isBlank() ? objectMapper.createObjectNode()
                    : objectMapper.readTree(json);
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

    private Map<String, Object> map(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        return objectMapper.convertValue(node, new com.fasterxml.jackson.core.type.TypeReference<>() { });
    }

    private void createStages(PipelineRun run) {
        int order = 1;
        for (PipelineStageKey key : run.getPathType().stages()) {
            PipelineStage stage = new PipelineStage();
            stage.setTenantId(run.getTenantId());
            stage.setRunId(run.getRunId());
            stage.setStageKey(key);
            stage.setStageOrder(order++);
            stage.setStatus(PipelineStageStatus.PENDING);
            stage.setAttempt(0);
            stageRepository.save(stage);
        }
    }

    private void validateResources(PipelinePathType pathType, PipelineRunCreateRequest request) {
        if ((pathType == PipelinePathType.TRAIN_DEPLOY || pathType == PipelinePathType.TRAIN_ONLY)
                && (request.baseModelId() == null || request.datasetId() == null)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练路径必须选择基座模型和数据集");
        }
        if ((pathType == PipelinePathType.DEPLOY_ARTIFACT || pathType == PipelinePathType.EVAL_ARTIFACT)
                && request.artifactId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "部署/评测制品路径必须选择制品");
        }
        if (pathType == PipelinePathType.EVAL_ARTIFACT && request.evalSetId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "评测路径必须选择金标集");
        }
        if (pathType == PipelinePathType.DEPLOY_BASE && request.baseModelId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "直接部署基座路径必须选择基座模型");
        }
    }

    private void validateNodePermission(String nodeId) {
        if (blankToNull(nodeId) != null && !UserContext.isPlatformAdmin()) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅平台管理员可指定计算节点");
        }
    }

    private PipelineRun requireRun(String runId) {
        return runRepository.findByRunId(runId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "流水线运行不存在"));
    }

    private String configJson(PipelineRunCreateRequest request) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("engine", blankToNull(request.engine()) == null ? "vllm" : request.engine().trim());
        if (blankToNull(request.nodeId()) != null) {
            config.put("nodeId", request.nodeId().trim());
        }
        if (request.training() != null) {
            config.put("training", request.training());
        }
        if (request.deploy() != null) {
            config.put("deploy", request.deploy());
        }
        if (request.evalSetId() != null) {
            config.put("evalSetId", request.evalSetId());
        }
        if (request.evaluation() != null) {
            config.put("evaluation", request.evaluation());
        }
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "运行配置不合法");
        }
    }

    private void applyApprovalRule(PipelineRun run) {
        if (!approvalEnabled || "PENDING".equals(run.getApprovalStatus())) {
            return;
        }
        java.math.BigDecimal estimated = java.math.BigDecimal.ZERO;
        try {
            JsonNode estimate = run.getCostEstimateJson() == null ? null
                    : objectMapper.readTree(run.getCostEstimateJson());
            if (estimate != null && estimate.hasNonNull("estimatedTotalCny")) {
                estimated = estimate.path("estimatedTotalCny").decimalValue();
            }
        } catch (Exception ex) {  // noqa: BLE001
            estimated = java.math.BigDecimal.ZERO;
        }
        approvalRepository.match(run.getPathType().wire(), estimated).ifPresent(rule -> {
            run.setApprovalStatus("PENDING");
            run.setApprovalLevel(1);
            run.setApprovalLevelsJson(rule.getLevelsJson());
            int total = levelCount(run, 1);
            int levels = countLevels(run);
            run.setApprovalTotalLevels(Math.max(1, levels));
            run.setApprovalRequired(total);
            run.setApprovalApproved(0);
        });
    }

    private int countLevels(PipelineRun run) {
        try {
            JsonNode levels = run.getApprovalLevelsJson() == null ? null
                    : objectMapper.readTree(run.getApprovalLevelsJson());
            return levels != null && levels.isArray() && levels.size() > 0 ? levels.size() : 1;
        } catch (Exception ex) {  // noqa: BLE001
            return 1;
        }
    }

    private int levelCount(PipelineRun run, int level) {
        try {
            JsonNode levels = run.getApprovalLevelsJson() == null ? null
                    : objectMapper.readTree(run.getApprovalLevelsJson());
            if (levels == null || !levels.isArray() || levels.size() < level) {
                return 1;
            }
            return Math.max(1, levels.get(level - 1).path("count").asInt(1));
        } catch (Exception ex) {  // noqa: BLE001
            return 1;
        }
    }

    private String levelRole(PipelineRun run, int level) {
        try {
            JsonNode levels = run.getApprovalLevelsJson() == null ? null
                    : objectMapper.readTree(run.getApprovalLevelsJson());
            if (levels == null || !levels.isArray() || levels.size() < level) {
                return null;
            }
            return levels.get(level - 1).path("role").asText(null);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private String estimateJson() {
        Map<String, Object> baseline = baseline(20, false);
        Map<?, ?> training = (Map<?, ?>) baseline.get("training");
        Map<?, ?> cost = (Map<?, ?>) baseline.get("cost");
        Map<String, Object> estimate = new LinkedHashMap<>();
        estimate.put("estimatedDurationMs", training == null ? 0 : training.get("avgDurationMs"));
        estimate.put("estimatedTotalCny", cost == null ? 0 : cost.get("avgTotalCny"));
        estimate.put("source", "history");
        estimate.put("note", "基于最近成功运行历史估算");
        try {
            return objectMapper.writeValueAsString(estimate);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private PipelineRunResponse toResponse(PipelineRun run, List<PipelineStage> stages) {
        return toResponse(run, stages, null);
    }

    private PipelineRunResponse toResponse(PipelineRun run, List<PipelineStage> stages,
                                           List<PipelineResourceRef> resources) {
        List<PipelineStageResponse> stageRows = stages == null ? null : stages.stream()
                .map(stage -> new PipelineStageResponse(
                        stage.getStageKey().wire(), stage.getStageKey().label(), stage.getStageOrder(),
                        stage.getStatus().wire(), stage.isReused(), stage.getSourceType(),
                        stage.getSourceId(), stage.getAttempt(), stage.getNodeId(),
                        stage.getStartedAt(),
                        stage.getFinishedAt(), stage.getErrorCode(), stage.getErrorMessage(),
                        stage.getMetricsJson()))
                .toList();
        return new PipelineRunResponse(run.getId(), run.getRunId(), run.getName(),
                run.getPathType().wire(), run.getTemplateKey(), run.getStatus().wire(),
                run.getPreflightStatus() == null ? null : run.getPreflightStatus().wire(),
                run.getPreflightSnapshotId(), run.getCurrentStage(), run.getBaseModelId(),
                run.getDatasetId(), run.getArtifactId(), run.getEndpointId(), run.getConfigJson(),
                run.getDepartmentId(), run.getProjectId(), run.getPriority(),
                run.getApprovalStatus(), run.getApprovalNote(),
                run.getApprovedBy(), run.getApprovedAt(), run.getApprovalRequired(), run.getApprovalApproved(),
                run.getApprovalLevel(), run.getApprovalTotalLevels(), run.getCostEstimateJson(), run.getCostActualJson(), run.getCreatedBy(),
                run.getRetryCount(), run.getMaxRetry(), run.getCreatedAt(), run.getStartedAt(),
                run.getFinishedAt(), run.getErrorCode(), run.getErrorMessage(),
                run.canRetry(), Math.max(0, run.getMaxRetry() - run.getRetryCount()),
                run.getStatus().isTerminal(), stageRows, resources);
    }

    private List<PipelineResourceRef> resourceRefs(PipelineRun run, List<PipelineStage> stages) {
        String trainingKey = String.valueOf(stageSource(stages, PipelineStageKey.TRAINING));
        String endpointKey = String.valueOf(run.getEndpointId() != null ? run.getEndpointId()
                : stageSource(stages, PipelineStageKey.INFERENCE));
        String evalKey = String.valueOf(stageSource(stages, PipelineStageKey.EVALUATION));
        String nodeKey = nodeId(run.getConfigJson());
        String key = String.join(":", String.valueOf(run.getBaseModelId()), String.valueOf(run.getDatasetId()),
                String.valueOf(run.getArtifactId()), trainingKey, endpointKey, evalKey, String.valueOf(nodeKey));
        CachedResources cached = resourceCache.get(run.getRunId());
        if (cached != null && cached.key().equals(key) && cached.expiresAt() > System.currentTimeMillis()) {
            return cached.refs();
        }
        if (resourceCache.size() > 500) {
            resourceCache.clear();
        }
        Map<String, PipelineResourceRef> refs = new LinkedHashMap<>();
        addResource(refs, "BASE_MODEL", run.getBaseModelId(),
                run.getBaseModelId() == null ? null : resourceClient.baseModel(run.getBaseModelId()),
                "/base-models/");
        addResource(refs, "DATASET", run.getDatasetId(),
                run.getDatasetId() == null ? null : resourceClient.dataset(run.getDatasetId()),
                "/datasets/");
        addResource(refs, "ARTIFACT", run.getArtifactId(),
                run.getArtifactId() == null ? null : resourceClient.artifact(run.getArtifactId()),
                "/artifacts/");
        Long trainingId = stageSource(stages, PipelineStageKey.TRAINING);
        addResource(refs, "TRAINING", trainingId,
                trainingId == null ? null : resourceClient.trainingJob(trainingId),
                "/training/");
        Long endpointId = run.getEndpointId() != null ? run.getEndpointId()
                : stageSource(stages, PipelineStageKey.INFERENCE);
        addResource(refs, "INFERENCE", endpointId,
                endpointId == null ? null : resourceClient.inferenceEndpoint(endpointId),
                "/inference/");
        Long evalTaskId = stageSource(stages, PipelineStageKey.EVALUATION);
        addResource(refs, "EVALUATION", evalTaskId,
                evalTaskId == null ? null : resourceClient.evalTask(evalTaskId),
                "/eval/");
        String nodeId = nodeId(run.getConfigJson());
        if (nodeId != null) {
            JsonNode node = resourceClient.node(nodeId);
            refs.put("NODE:" + nodeId, resource("NODE", nodeId, node,
                    "/nodes/", "hostname"));
        }
        List<PipelineResourceRef> result = new ArrayList<>(refs.values());
        resourceCache.put(run.getRunId(), new CachedResources(key,
                System.currentTimeMillis() + 30000, result));
        return result;
    }

    private void addResource(Map<String, PipelineResourceRef> refs, String kind, Long id,
                             JsonNode node, String linkPrefix) {
        if (id == null) {
            return;
        }
        String value = String.valueOf(id);
        refs.put(kind + ":" + value, resource(kind, value, node, linkPrefix, "name"));
    }

    private PipelineResourceRef resource(String kind, String id, JsonNode node,
                                         String linkPrefix, String nameField) {
        if (node == null) {
            return new PipelineResourceRef(kind, id, "资源已删除或不可访问", "MISSING", null, false);
        }
        String name = text(node, nameField);
        if (name == null) {
            name = text(node, "name");
        }
        if (name == null) {
            name = text(node, "displayName");
        }
        if (name == null) {
            name = id;
        }
        String status = text(node, "status");
        if (status == null) {
            status = text(node, "state");
        }
        return new PipelineResourceRef(kind, id, name, status, linkPrefix + id, true);
    }

    private static String text(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        String value = node.path(field).asText();
        return value == null || value.isBlank() ? null : value;
    }

    private String nodeId(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return null;
        }
        try {
            JsonNode config = objectMapper.readTree(configJson);
            String direct = config.path("nodeId").asText(null);
            if (direct != null && !direct.isBlank()) {
                return direct;
            }
            String training = config.path("training").path("nodeId").asText(null);
            return training == null || training.isBlank() ? null : training;
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private static Long stageSource(List<PipelineStage> stages, PipelineStageKey key) {
        if (stages == null) {
            return null;
        }
        return stages.stream().filter(s -> s.getStageKey() == key)
                .map(PipelineStage::getSourceId).filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
    }

    private record CachedResources(String key, long expiresAt,
                                   List<PipelineResourceRef> refs) {
    }

    private static PipelinePathType parsePath(String value) {
        try {
            return PipelinePathType.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的流水线路径: " + value);
        }
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "时间格式不合法: " + value);
        }
    }

    private static String autoName(PipelinePathType pathType) {
        return "pipeline-" + pathType.wire().toLowerCase() + "-"
                + UUID.randomUUID().toString().substring(0, 8);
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

    private static String actor() {
        UserContext context = UserContext.get();
        return context == null || context.getUsername() == null ? "user" : context.getUsername();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
