/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanListItem;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.domain.entity.CompressionPlanIdempotency;
import com.maas.compress.domain.port.CompressionPlanAuditPort;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.repository.CompressionPlanIdempotencyRepository;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 压缩方案服务：DAG 定义、布局、Clone 与执行状态同步。
 *
 * <p>分层：app。支持 TRANSFORM/EVALUATE/GATE/REGISTER 与显式上游绑定。</p>
 */
@Service
public class CompressionPlanService {

    private static final Logger log = LoggerFactory.getLogger(CompressionPlanService.class);

    private final CompressionPlanRepository planRepository;
    private final CompressionJobRepository jobRepository;
    private final ObjectMapper objectMapper;
    private final CompressionPlanCompiler compiler;
    private final CompressionPlanIdempotencyRepository idempotencyRepository;
    private final CompressionPlanAuditPort auditPort;
    private final boolean enabled;

    public CompressionPlanService(CompressionPlanRepository planRepository,
                                  CompressionJobRepository jobRepository,
                                  ObjectMapper objectMapper,
                                  CompressionPlanCompiler compiler,
                                  CompressionPlanIdempotencyRepository idempotencyRepository,
                                  CompressionPlanAuditPort auditPort,
                                  @Value("${maas.compression.plan.enabled:true}") boolean enabled) {
        this.planRepository = planRepository;
        this.jobRepository = jobRepository;
        this.objectMapper = objectMapper;
        this.compiler = compiler;
        this.idempotencyRepository = idempotencyRepository;
        this.auditPort = auditPort;
        this.enabled = enabled;
    }

    /** 创建线性 Plan（draft）。 */
    @Transactional
    public PlanDetail createPlan(CompressionPlanCreateRequest request) {
        return createPlanInternal(request);
    }

    /** 创建 Plan（draft），支持 Idempotency-Key。 */
    @Transactional
    public PlanDetail createPlan(CompressionPlanCreateRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return createPlanInternal(request);
        }
        long tenantId = TenantContext.getTenantId();
        String userId = currentUserKey();
        String requestHash = sha256(objectMapper.valueToTree(request).toString());
        idempotencyRepository.lock(tenantId, userId, idempotencyKey);
        CompressionPlanIdempotency existing = idempotencyRepository
                .find(tenantId, userId, idempotencyKey).orElse(null);
        if (existing != null) {
            if (!requestHash.equals(existing.requestHash())) {
                throw new BizException(ErrorCode.DATA_CONFLICT,
                        "Idempotency-Key 已用于不同的创建请求");
            }
            return detail(tenantId, existing.planId());
        }
        PlanDetail detail = createPlanInternal(request);
        idempotencyRepository.save(new CompressionPlanIdempotency(null, tenantId, userId,
                idempotencyKey, requestHash, detail.plan().id(), null,
                OffsetDateTime.now().plusHours(24)));
        return detail;
    }

    private PlanDetail createPlanInternal(CompressionPlanCreateRequest request) {
        if (!enabled) {
            throw new BizException(ErrorCode.COMPRESS_EXECUTOR_DISABLED, "CompressionPlan 未启用");
        }
        if (request.sourceArtifactId() == null && request.sourceModelId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "必须指定源制品或基模");
        }
        compiler.validateDefinition(request);
        validateCalibrationInput(request);
        long tenantId = TenantContext.getTenantId();
        ObjectNode inputs = objectMapper.createObjectNode();
        inputs.put("sourceArtifactId", request.sourceArtifactId());
        inputs.put("sourceModelId", request.sourceModelId());
        inputs.put("calibrationDatasetId", request.calibrationDatasetId());
        String hash = sha256(inputs + "|" + request.steps());
        CompressionPlan plan = planRepository.save(new CompressionPlan(null, tenantId, request.name(),
                "draft", request.templateId() == null ? "linear" : request.templateId(),
                null, null, null, inputs.toString(), hash, 1, parseAuditUser(), null, null));
        saveDefinition(plan, request);
        saveLayout(plan, request);
        auditPort.record("plan.create", plan.id(), detail("name", plan.name(),
                "templateId", plan.templateId()));
        return detailOf(plan);
    }

    /** 清理过期幂等键。 */
    @Scheduled(fixedDelayString = "${maas.compression.plan.idempotency-cleanup-ms:3600000}")
    public void cleanupIdempotency() {
        idempotencyRepository.deleteExpired(1000);
    }

    private String currentUserKey() {
        String value = AuditUser.current();
        return value == null || value.isBlank() ? "anonymous" : value;
    }

    private Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private void saveDefinition(CompressionPlan plan, CompressionPlanCreateRequest request) {
        long tenantId = plan.tenantId();
        List<CompressionPlanCreateRequest.Edge> effectiveEdges = request.edges() == null
                || request.edges().isEmpty() ? linearEdges(request.steps()) : request.edges();
        Map<String, List<String>> predecessors = new HashMap<>();
        for (CompressionPlanCreateRequest.Edge edge : effectiveEdges) {
            predecessors.computeIfAbsent(edge.toStepKey(), key -> new ArrayList<>())
                    .add(edge.fromStepKey());
        }
        List<CompressionPlanStep> saved = new ArrayList<>();
        Map<String, CompressionPlanStep> byKey = new HashMap<>();
        for (CompressionPlanCreateRequest.Step step : request.steps()) {
            ObjectNode params = objectMapper.valueToTree(step.params() == null
                    ? Map.of() : step.params());
            List<String> from = predecessors.getOrDefault(step.stepKey(), List.of());
            String explicitSource = params.path("sourceStepKey").asText(null);
            String sourceStepKey = explicitSource == null || explicitSource.isBlank()
                    ? (from.size() == 1 ? from.get(0) : null) : explicitSource;
            ObjectNode stepInputs = objectMapper.createObjectNode();
            if (sourceStepKey == null) {
                stepInputs.put("source", "plan.source");
            } else {
                stepInputs.put("source", sourceStepKey + ".checkpoint");
                stepInputs.put("sourceStepKey", sourceStepKey);
            }
            stepInputs.put("calibration", "plan.calibrationDatasetId");
            var inputPorts = stepInputs.putArray("ports");
            CompressionStepPorts.inputs(step.stepType()).forEach(inputPorts::add);
            var sourceSteps = stepInputs.putArray("predecessors");
            from.forEach(sourceSteps::add);
            ObjectNode schema = objectMapper.createObjectNode();
            schema.put("output_key", "checkpoint");
            schema.put("type", "model_checkpoint");
            schema.put("format", step.subtype() != null
                    && "gguf".equalsIgnoreCase(step.subtype()) ? "gguf" : "safetensors");
            var outputPorts = schema.putArray("ports");
            CompressionStepPorts.outputs(step.stepType()).forEach(outputPorts::add);
            CompressionPlanStep savedStep = planRepository.saveStep(new CompressionPlanStep(
                    null, tenantId, plan.id(), step.stepKey(),
                    step.stepType() == null ? "TRANSFORM" : step.stepType().toUpperCase(),
                    step.subtype(), step.displayName() == null ? step.stepKey() : step.displayName(),
                    params.toString(), stepInputs.toString(), schema.toString(), null));
            saved.add(savedStep);
            byKey.put(step.stepKey(), savedStep);
        }
        for (CompressionPlanCreateRequest.Edge edge : effectiveEdges) {
            CompressionPlanStep from = byKey.get(edge.fromStepKey());
            CompressionPlanStep to = byKey.get(edge.toStepKey());
            planRepository.saveEdge(new CompressionPlanEdge(null, tenantId, plan.id(),
                    from.id(), to.id(),
                    edge.condition() == null ? "always" : edge.condition(), null));
        }
    }

    private List<CompressionPlanCreateRequest.Edge> linearEdges(
            List<CompressionPlanCreateRequest.Step> steps) {
        List<CompressionPlanCreateRequest.Edge> edges = new ArrayList<>();
        for (int i = 1; i < steps.size(); i++) {
            edges.add(new CompressionPlanCreateRequest.Edge(steps.get(i - 1).stepKey(),
                    steps.get(i).stepKey(), "always"));
        }
        return edges;
    }

    /** 更新草稿 Plan 定义。 */
    @Transactional
    public PlanDetail updateDraft(Long planId, CompressionPlanCreateRequest request) {
        if (!enabled) {
            throw new BizException(ErrorCode.COMPRESS_EXECUTOR_DISABLED, "CompressionPlan 未启用");
        }
        if (request.sourceArtifactId() == null && request.sourceModelId() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "必须指定源制品或基模");
        }
        compiler.validateDefinition(request);
        validateCalibrationInput(request);
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        if (!"draft".equalsIgnoreCase(plan.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅草稿方案可编辑");
        }
        if (request.revision() != null && !request.revision().equals(plan.revision())) {
            throw new BizException(ErrorCode.DATA_CONFLICT, "方案已被其他会话修改，请刷新后重试");
        }
        ObjectNode inputs = objectMapper.createObjectNode();
        inputs.put("sourceArtifactId", request.sourceArtifactId());
        inputs.put("sourceModelId", request.sourceModelId());
        inputs.put("calibrationDatasetId", request.calibrationDatasetId());
        String hash = sha256(inputs + "|" + request.steps());
        CompressionPlan updated = new CompressionPlan(plan.id(), tenantId, request.name(),
                plan.status(), request.templateId() == null ? "linear" : request.templateId(),
                plan.profileRef(), plan.profileSnapshot(), hash, inputs.toString(), hash,
                (plan.revision() == null ? 1 : plan.revision()) + 1, plan.createdBy(),
                plan.createdAt(), OffsetDateTime.now());
        planRepository.clearDefinition(tenantId, planId);
        saveDefinition(updated, request);
        saveLayout(updated, request);
        planRepository.updatePlan(updated);
        return detailOf(updated);
    }

    private void validateCalibrationInput(CompressionPlanCreateRequest request) {
        if (request.calibrationDatasetId() != null) {
            return;
        }
        boolean needsCalibration = request.steps().stream().anyMatch(step ->
                "TRANSFORM".equalsIgnoreCase(step.stepType())
                        && ("awq".equalsIgnoreCase(step.subtype())
                        || "gptq".equalsIgnoreCase(step.subtype())
                        || "prune".equalsIgnoreCase(step.subtype())));
        if (needsCalibration) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "方案包含 AWQ/GPTQ/prune 步骤，但未配置校准数据集");
        }
    }

    /** 校验 Plan 并置 validated。 */
    @Transactional
    public PlanDetail validatePlan(Long planId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, planId);
        compiler.validateForRun(steps, planRepository.listEdges(tenantId, planId));
        planRepository.updatePlanStatus(tenantId, planId, "validated");
        return detailOf(planRepository.findById(tenantId, planId).orElse(plan));
    }

    /** 复制方案为新草稿：只复制定义，不复制 run/产物。 */
    @Transactional
    public PlanDetail clonePlan(Long sourcePlanId, com.maas.compress.adapter.web.dto.CompressionPlanCloneRequest request) {
        if (!enabled) {
            throw new BizException(ErrorCode.COMPRESS_EXECUTOR_DISABLED, "CompressionPlan 未启用");
        }
        long tenantId = TenantContext.getTenantId();
        CompressionPlan source = planRepository.findById(tenantId, sourcePlanId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        if ("running".equalsIgnoreCase(source.status())) {
            throw new BizException(ErrorCode.DATA_CONFLICT, "方案正在运行，暂不能复制");
        }
        if (request.sourceModelId() != null && request.sourceArtifactId() != null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "sourceModelId 与 sourceArtifactId 只能二选一");
        }
        ObjectNode inputs = readObject(source.inputsJson());
        if (request.sourceArtifactId() != null) {
            inputs.put("sourceArtifactId", request.sourceArtifactId());
            inputs.putNull("sourceModelId");
        } else if (request.sourceModelId() != null) {
            inputs.put("sourceModelId", request.sourceModelId());
            inputs.putNull("sourceArtifactId");
        }
        if (request.calibrationDatasetId() != null) {
            inputs.put("calibrationDatasetId", request.calibrationDatasetId());
        }
        List<CompressionPlanStep> sourceSteps = planRepository.listSteps(tenantId, sourcePlanId);
        List<CompressionPlanEdge> sourceEdges = planRepository.listEdges(tenantId, sourcePlanId);
        String name = request.name() == null || request.name().isBlank()
                ? source.name() + "-copy" : request.name().trim();
        String hash = sha256(inputs + "|" + sourceSteps + "|" + sourceEdges);
        CompressionPlan cloned = planRepository.save(new CompressionPlan(null, tenantId, name,
                "draft", source.templateId(), source.profileRef(), source.profileSnapshot(),
                hash, inputs.toString(), hash, 1, parseAuditUser(), null, null));
        java.util.Map<Long, Long> idMap = new java.util.HashMap<>();
        for (CompressionPlanStep step : sourceSteps) {
            CompressionPlanStep saved = planRepository.saveStep(new CompressionPlanStep(null,
                    tenantId, cloned.id(), step.stepKey(), step.stepType(), step.subtype(),
                    step.displayName(), step.paramsJson(), step.inputsJson(),
                    step.outputsSchema(), null));
            idMap.put(step.id(), saved.id());
        }
        for (CompressionPlanEdge edge : sourceEdges) {
            planRepository.saveEdge(new CompressionPlanEdge(null, tenantId, cloned.id(),
                    idMap.get(edge.fromStepId()), idMap.get(edge.toStepId()), edge.condition(), null));
        }
        String layout = planRepository.findLayout(tenantId, sourcePlanId);
        if (layout != null) {
            planRepository.saveLayout(tenantId, cloned.id(), layout);
        }
        log.info("[PLAN] cloned source={} target={} steps={} edges={}",
                sourcePlanId, cloned.id(), sourceSteps.size(), sourceEdges.size());
        return detailOf(cloned);
    }

    /** 删除草稿 plan。 */
    @Transactional
    public void deleteDraft(Long planId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        if (!"draft".equalsIgnoreCase(plan.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅草稿方案可删除");
        }
        planRepository.deleteDraft(tenantId, planId);
        auditPort.record("plan.delete", planId, Map.of("name", plan.name()));
    }

    /** 方案列表（支持名称/模型/创建人/状态/方法/日期/归档范围筛选）。 */
    public PageResult<CompressionPlanListItem> list(String keyword, String status, String method,
                                                     java.time.LocalDate createdFrom,
                                                     java.time.LocalDate createdTo,
                                                     String scope, String sort,
                                                     long page, long size) {
        return planRepository.pagePlans(TenantContext.getTenantId(), keyword, status, method,
                createdFrom, createdTo, scope, parseAuditUser(), sort, page, size);
    }

    /** 归档方案；只影响默认列表可见性，不改变执行状态。 */
    @Transactional
    public void archive(Long planId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        if ("running".equalsIgnoreCase(plan.status())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "执行中的方案不可归档");
        }
        planRepository.archive(tenantId, planId, parseAuditUser());
        auditPort.record("plan.archive", planId, Map.of("name", plan.name()));
    }

    /** 取消归档。 */
    @Transactional
    public void unarchive(Long planId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        planRepository.unarchive(tenantId, planId);
        auditPort.record("plan.unarchive", planId, Map.of("name", plan.name()));
    }

    /** 查询 plan 详情（按 plan ID）。 */
    public PlanDetail detail(long tenantId, long planId) {
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        return detailOf(plan);
    }

    /** 查询 plan 详情（按 job ID）。 */
    public PlanDetail detailByJob(long tenantId, long jobId) {
        CompressionPlan plan = planRepository.findByJobId(tenantId, jobId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "该任务没有执行计划"));
        return detailOf(plan);
    }

    private PlanDetail detailOf(CompressionPlan plan) {
        long tenantId = plan.tenantId();
        List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, plan.id());
        CompressionPlanRun run = planRepository.latestRun(tenantId, plan.id()).orElse(null);
        List<CompressionStepRun> stepRuns = run == null ? List.of()
                : planRepository.listStepRuns(tenantId, run.id());
        return new PlanDetail(plan, steps, planRepository.listEdges(tenantId, plan.id()),
                run, stepRuns, planRepository.findLayout(tenantId, plan.id()));
    }

    /** 为新建压缩任务包装单节点 plan。 */
    @Transactional
    public void attachSingleStep(CompressionJob job) {
        if (!enabled || job.getPlanId() != null) {
            return;
        }
        long tenantId = TenantContext.getTenantId();
        ObjectNode inputs = objectMapper.createObjectNode();
        inputs.put("sourceModelId", job.getSourceModelId());
        inputs.put("sourceArtifactId", job.getSourceArtifactId());
        inputs.put("calibrationDatasetId", job.getCalibrationDatasetId());
        inputs.put("method", job.getMethod() == null ? null : job.getMethod().wire());
        inputs.put("targetQuant", job.getTargetQuant() == null ? null : job.getTargetQuant().wire());

        ObjectNode params = readObject(job.getConfigJson());
        ObjectNode stepInputs = objectMapper.createObjectNode();
        stepInputs.put("source", "plan.source");
        stepInputs.put("calibration", "plan.calibrationDatasetId");
        ObjectNode outputsSchema = objectMapper.createObjectNode();
        outputsSchema.put("output_key", "checkpoint");
        outputsSchema.put("type", "model_checkpoint");
        outputsSchema.put("format", "safetensors");

        String hash = sha256(inputs + "|" + params + "|" + stepInputs);
        CompressionPlan plan = planRepository.save(new CompressionPlan(null, tenantId,
                job.getName() + "-plan", "running", "single-transform", null, null, null,
                inputs.toString(), hash, 1, parseAuditUser(), null, null));
        CompressionPlanStep step = planRepository.saveStep(new CompressionPlanStep(null, tenantId,
                plan.id(), "transform",
                "TRANSFORM", job.getMethod() == null ? null : job.getMethod().wire(),
                "压缩转换", params.toString(), stepInputs.toString(), outputsSchema.toString(), null));
        OffsetDateTime now = OffsetDateTime.now();
        CompressionPlanRun run = planRepository.saveRun(new CompressionPlanRun(null, tenantId,
                plan.id(), "running", hash, parseAuditUser(), now, null, null, null));
        CompressionStepRun stepRun = planRepository.saveStepRun(new CompressionStepRun(null, tenantId,
                run.id(), step.id(), "queued", 0, 0, job.getId(), null, null, null, null, null, null));
        job.setPlanId(plan.id());
        job.setPlanRunId(run.id());
        job.setPlanStepRunId(stepRun.id());
        jobRepository.update(job);
        log.info("[PLAN] attached job={} plan={} run={} stepRun={}",
                job.getId(), plan.id(), run.id(), stepRun.id());
    }

    /** 从 job 状态同步 step_run/run/plan。 */
    @Transactional
    public void syncFromJob(CompressionJob job) {
        if (job.getPlanStepRunId() == null) {
            return;
        }
        long tenantId = TenantContext.getTenantId();
        CompressionStepRun current = planRepository.findStepRun(tenantId, job.getPlanStepRunId())
                .orElse(null);
        if (current == null) {
            return;
        }
        String stepStatus = mapStatus(job.getStatus());
        String outputs = current.outputsJson();
        if (job.getStatus() == CompressStatus.SUCCEEDED) {
            ObjectNode out = objectMapper.createObjectNode();
            out.put("output_key", "checkpoint");
            out.put("type", "model_checkpoint");
            out.put("artifact_id", job.getOutputArtifactId());
            out.put("format", "safetensors");
            outputs = out.toString();
        }
        CompressionStepRun updated = new CompressionStepRun(current.id(), current.tenantId(),
                current.runId(), current.stepId(), stepStatus, current.attempt(),
                job.getProgress() == null ? current.progress() : job.getProgress(), job.getId(),
                outputs, current.metricsJson(), job.getErrorMessage(), job.getStartedAt(),
                job.getFinishedAt(), current.createdAt());
        planRepository.updateStepRun(updated);
        boolean singleStep = planRepository.listSteps(tenantId, job.getPlanId()).size() <= 1;
        if (job.isTerminal() && singleStep) {
            CompressionPlanRun run = planRepository.latestRun(tenantId, job.getPlanId()).orElse(null);
            if (run != null) {
                planRepository.updateRun(new CompressionPlanRun(run.id(), run.tenantId(), run.planId(),
                        stepStatus, run.profileHash(), run.triggeredBy(), run.startedAt(),
                        job.getFinishedAt(), job.getErrorMessage(), run.createdAt()));
            }
            planRepository.updatePlanStatus(tenantId, job.getPlanId(), stepStatus);
        }
    }

    private static String mapStatus(CompressStatus status) {
        if (status == null) return "pending";
        return switch (status) {
            case PENDING, QUEUED -> "queued";
            case RUNNING -> "running";
            case SUCCEEDED -> "succeeded";
            case FAILED -> "failed";
            case CANCELLED -> "cancelled";
        };
    }

    private ObjectNode readObject(String json) {
        if (json == null || json.isBlank()) return objectMapper.createObjectNode();
        try {
            JsonNode node = objectMapper.readTree(json);
            return node.isObject() ? (ObjectNode) node : objectMapper.createObjectNode();
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static Long parseAuditUser() {
        String value = AuditUser.current();
        if (value == null) return null;
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) out.append(String.format("%02x", b));
            return out.toString();
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "plan hash 计算失败");
        }
    }

    private void saveLayout(CompressionPlan plan, CompressionPlanCreateRequest request) {
        if (request.layout() != null && request.layout().isObject()) {
            planRepository.saveLayout(plan.tenantId(), plan.id(), request.layout().toString());
        }
    }

    /** 只读 plan 详情。 */
    public record PlanDetail(CompressionPlan plan, List<CompressionPlanStep> steps,
                             List<CompressionPlanEdge> edges, CompressionPlanRun run,
                             List<CompressionStepRun> stepRuns, String layoutJson) {
    }
}
