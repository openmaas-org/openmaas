/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.app.dto.CompressJobCreateCmd;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.domain.entity.QualityReport;
import com.maas.compress.domain.port.ArtifactRegistrar;
import com.maas.compress.domain.port.CompressionNotificationPort;
import com.maas.compress.domain.port.CompressionPlanAuditPort;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;
import com.maas.compress.infrastructure.rpc.HttpEvalTaskClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Plan 执行器：按单根 DAG 串行调度步骤，并推进 step/run/plan 状态。
 *
 * <p>分层：app。支持条件边、输入绑定与运行时 flag 回滚。</p>
 */
@Service
public class CompressionPlanExecutor {

    private static final Logger log = LoggerFactory.getLogger(CompressionPlanExecutor.class);
    private final String executorOwner = java.util.UUID.randomUUID().toString();

    private final CompressionPlanRepository planRepository;
    private final CompressionJobRepository jobRepository;
    private final CompressionPlanService planService;
    private final CompressionPlanCompiler compiler;
    private final CompressJobCommandService commandService;
    private final ObjectMapper objectMapper;
    private final HttpEvalTaskClient evalTaskClient;
    private final QualityReportService qualityReportService;
    private final ArtifactRegistrar artifactRegistrar;
    private final CompressionPlanAuditPort auditPort;
    private final CompressionNotificationPort notificationPort;
    private final int maxParallel;
    private final boolean enabled;

    public CompressionPlanExecutor(CompressionPlanRepository planRepository,
                                   CompressionJobRepository jobRepository,
                                   CompressionPlanService planService,
                                   CompressionPlanCompiler compiler,
                                   CompressJobCommandService commandService,
                                   ObjectMapper objectMapper,
                                   HttpEvalTaskClient evalTaskClient,
                                   QualityReportService qualityReportService,
                                   ArtifactRegistrar artifactRegistrar,
                                   CompressionPlanAuditPort auditPort,
                                   CompressionNotificationPort notificationPort,
                                   @Value("${maas.compression.plan.executor.max-parallel:1}") int maxParallel,
                                   @Value("${maas.compression.plan.executor.enabled:false}") boolean enabled) {
        this.planRepository = planRepository;
        this.jobRepository = jobRepository;
        this.planService = planService;
        this.compiler = compiler;
        this.commandService = commandService;
        this.objectMapper = objectMapper;
        this.evalTaskClient = evalTaskClient;
        this.qualityReportService = qualityReportService;
        this.artifactRegistrar = artifactRegistrar;
        this.auditPort = auditPort;
        this.notificationPort = notificationPort;
        this.maxParallel = Math.max(1, maxParallel);
        this.enabled = enabled;
    }

    /** 启动线性 plan。 */
    @Transactional
    public CompressionPlanRun start(long planId) {
        if (!enabled) {
            throw new BizException(ErrorCode.COMPRESS_EXECUTOR_DISABLED, "Plan Executor 未启用");
        }
        long tenantId = TenantContext.getTenantId();
        CompressionPlan plan = planRepository.findById(tenantId, planId)
                .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在"));
        List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, planId);
        compiler.validateForRun(steps, planRepository.listEdges(tenantId, planId));
        assertPlanPreconditions(plan, steps);
        OffsetDateTime now = OffsetDateTime.now();
        CompressionPlanRun run = planRepository.saveRun(new CompressionPlanRun(null, tenantId,
                plan.id(), "running", plan.profileHash(), null, now, null, null, null));
        for (CompressionPlanStep step : steps) {
            planRepository.saveStepRun(new CompressionStepRun(null, tenantId, run.id(), step.id(),
                    "pending", 0, 0, null, null, null, null, null, null, null));
        }
        planRepository.updatePlanStatus(tenantId, planId, "running");
        auditPort.record("plan.run", planId, Map.of("runId", run.id()));
        advance(run);
        return run;
    }

    private void assertPlanPreconditions(CompressionPlan plan, List<CompressionPlanStep> steps) {
        java.util.Set<String> methods = new java.util.HashSet<>();
        boolean needsCalibration = false;
        for (CompressionPlanStep step : steps) {
            if (!"TRANSFORM".equalsIgnoreCase(step.stepType())) {
                continue;
            }
            if (step.subtype() != null) {
                methods.add(step.subtype().toLowerCase());
            }
            if ("awq".equalsIgnoreCase(step.subtype()) || "gptq".equalsIgnoreCase(step.subtype())
                    || "prune".equalsIgnoreCase(step.subtype())) {
                needsCalibration = true;
            }
        }
        JsonNode inputs = read(plan.inputsJson());
        commandService.assertSourceAvailable(asLong(inputs.path("sourceModelId")),
                asLong(inputs.path("sourceArtifactId")));
        commandService.assertCompressorsOnline(methods);
        for (CompressionPlanStep step : steps) {
            if (!"EVALUATE".equalsIgnoreCase(step.stepType())) {
                continue;
            }
            java.util.Map<String, Object> params = params(step);
            Long evalTaskId = asLongValue(params.get("evalTaskId"));
            if (evalTaskId != null) {
                evalTaskClient.detail(evalTaskId);
                continue;
            }
            Long evalSetId = asLongValue(params.get("evalSetId"));
            Long inferenceInstanceId = asLongValue(params.get("inferenceInstanceId"));
            if (evalSetId == null || inferenceInstanceId == null) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "EVALUATE 需提供 evalTaskId 或 evalSetId+inferenceInstanceId: "
                                + step.stepKey());
            }
            evalTaskClient.requireEvalSet(evalSetId);
            evalTaskClient.requireRunningInference(inferenceInstanceId);
        }
        if (needsCalibration) {
            if (asLong(inputs.path("calibrationDatasetId")) == null) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "方案包含 AWQ/GPTQ/prune 步骤，但未配置校准数据集");
            }
        }
    }

    /** 取消当前 plan 的 running run。 */
    @Transactional
    public void cancel(long planId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlanRun run = planRepository.latestRun(tenantId, planId).orElse(null);
        if (run == null || !"running".equals(run.status())) {
            return;
        }
        List<CompressionStepRun> stepRuns = planRepository.listStepRuns(tenantId, run.id());
        for (CompressionStepRun stepRun : stepRuns) {
            if (stepRun.jobId() != null && ("running".equals(stepRun.status())
                    || "queued".equals(stepRun.status()) || "pending".equals(stepRun.status()))) {
                try {
                    commandService.cancel(stepRun.jobId());
                } catch (Exception ex) {
                    log.warn("[PLAN] cancel job failed run={} job={} error={}",
                            run.id(), stepRun.jobId(), ex.getMessage());
                }
            }
            if (!isTerminal(stepRun.status())) {
                String cancelledStatus = stepRun.jobId() == null ? "skipped" : "cancelled";
                planRepository.updateStepRun(new CompressionStepRun(stepRun.id(), tenantId,
                        stepRun.runId(), stepRun.stepId(), cancelledStatus, stepRun.attempt(),
                        stepRun.progress(), stepRun.jobId(), stepRun.outputsJson(),
                        stepRun.metricsJson(), "plan cancelled", stepRun.startedAt(),
                        OffsetDateTime.now(), stepRun.createdAt()));
            }
        }
        planRepository.updateRun(new CompressionPlanRun(run.id(), tenantId, run.planId(), "cancelled",
                run.profileHash(), run.triggeredBy(), run.startedAt(), OffsetDateTime.now(),
                "plan cancelled", run.createdAt()));
        planRepository.updatePlanStatus(tenantId, planId, "cancelled");
        auditPort.record("plan.cancel", planId, Map.of("runId", run.id()));
    }

    /** 手动重试失败步骤，并重置其下游步骤。 */
    @Transactional
    public void retryStep(long planId, long stepRunId) {
        long tenantId = TenantContext.getTenantId();
        CompressionPlanRun run = planRepository.latestRun(tenantId, planId).orElse(null);
        if (run == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "方案没有运行记录");
        }
        List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, planId);
        assertPlanPreconditions(planRepository.findById(tenantId, planId).orElseThrow(
                () -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在")), steps);
        List<CompressionPlanEdge> edges = planRepository.listEdges(tenantId, planId);
        List<CompressionStepRun> stepRuns = planRepository.listStepRuns(tenantId, run.id());
        CompressionStepRun target = stepRuns.stream().filter(s -> s.id().equals(stepRunId))
                .findFirst().orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "步骤运行不存在"));
        if (!"failed".equals(target.status()) && !"cancelled".equals(target.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅失败/取消步骤可重试");
        }
        java.util.Map<Long, List<Long>> children = new HashMap<>();
        for (CompressionPlanEdge edge : edges) {
            children.computeIfAbsent(edge.fromStepId(), k -> new java.util.ArrayList<>())
                    .add(edge.toStepId());
        }
        java.util.Set<Long> reset = new HashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(target.stepId());
        while (!queue.isEmpty()) {
            Long id = queue.removeFirst();
            if (!reset.add(id)) {
                continue;
            }
            queue.addAll(children.getOrDefault(id, List.of()));
        }
        for (CompressionStepRun stepRun : stepRuns) {
            if (!reset.contains(stepRun.stepId())) {
                continue;
            }
            boolean isTarget = stepRun.id().equals(target.id());
            planRepository.updateStepRun(new CompressionStepRun(stepRun.id(), tenantId,
                    stepRun.runId(), stepRun.stepId(), "pending",
                    isTarget ? stepRun.attempt() + 1 : 0, 0, null, null, null, null,
                    null, null, stepRun.createdAt()));
        }
        planRepository.updateRun(new CompressionPlanRun(run.id(), tenantId, run.planId(),
                "running", run.profileHash(), run.triggeredBy(), run.startedAt(),
                null, null, run.createdAt()));
        planRepository.updatePlanStatus(tenantId, planId, "running");
        log.info("[PLAN] manual retry run={} stepRun={}", run.id(), stepRunId);
        advance(run);
    }

    /** 周期推进 running plan。 */
    @Scheduled(initialDelayString = "${maas.compression.plan.executor.initial-delay-ms:5000}",
            fixedDelayString = "${maas.compression.plan.executor.scan-interval-ms:5000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        if (!planRepository.tryAcquireExecutorLease(executorOwner, 30)) {
            log.debug("[PLAN] executor lease held by another replica");
            return;
        }
        for (CompressionPlanRun run : planRepository.listRunningRuns(50)) {
            try {
                advance(run);
            } catch (Exception ex) {
                log.warn("[PLAN] advance failed run={} error={}", run.id(), ex.getMessage());
            }
        }
    }

    /** 推进一步（DAG：单根、可配置并发；默认 max-parallel=1 保持串行）。 */
    void advance(CompressionPlanRun run) {
        long tenantId = run.tenantId();
        CompressionPlan plan = planRepository.findById(tenantId, run.planId()).orElse(null);
        if (plan == null) {
            finishRun(run, "failed", "plan not found");
            return;
        }
        List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, plan.id());
        List<CompressionPlanEdge> edges = planRepository.listEdges(tenantId, plan.id());
        List<CompressionStepRun> stepRuns = planRepository.listStepRuns(tenantId, run.id());
        if (stepRuns.isEmpty()) {
            finishRun(run, "failed", "no step runs");
            return;
        }
        // 同步已下发的压缩 job
        for (CompressionStepRun stepRun : stepRuns) {
            if (stepRun.jobId() == null || isTerminal(stepRun.status())) {
                continue;
            }
            CompressionJob job = jobRepository.findById(stepRun.jobId()).orElse(null);
            if (job == null) {
                finishRun(run, "failed", "step job not found");
                return;
            }
            planService.syncFromJob(job);
        }
        stepRuns = planRepository.listStepRuns(tenantId, run.id());
        // 轮询 EVALUATE 步骤
        for (CompressionStepRun stepRun : stepRuns) {
            if (!"running".equals(stepRun.status()) || stepRun.jobId() != null) {
                continue;
            }
            CompressionPlanStep step = stepById(steps, stepRun.stepId());
            if (step != null && "EVALUATE".equalsIgnoreCase(step.stepType())) {
                pollEval(tenantId, run, steps, edges, stepRun, step);
                return;
            }
        }
        stepRuns = planRepository.listStepRuns(tenantId, run.id());
        CompressionStepRun failedStep = stepRuns.stream()
                .filter(s -> "failed".equals(s.status()) || "cancelled".equals(s.status()))
                .findFirst().orElse(null);
        if (failedStep != null) {
            CompressionPlanStep failed = stepById(steps, failedStep.stepId());
            if (failed != null && retryable(failed, failedStep)) {
                planRepository.updateStepRun(new CompressionStepRun(failedStep.id(), tenantId,
                        failedStep.runId(), failedStep.stepId(), "pending", failedStep.attempt() + 1,
                        0, null, null, null, null, null, null, failedStep.createdAt()));
                log.info("[PLAN] retry step run={} step={} attempt={}", run.id(),
                        failed.stepKey(), failedStep.attempt() + 1);
                return;
            }
            // 失败后仍允许 on_failure 分支继续；无可执行分支时在下方统一收口。
        }
        long activeCount = stepRuns.stream().filter(s -> "running".equals(s.status())
                || "queued".equals(s.status())).count();
        int slots = Math.max(0, maxParallel - (int) activeCount);
        if (slots == 0) {
            return;
        }
        Set<Long> started = new HashSet<>();
        while (slots > 0) {
            CompressionStepRun current = null;
            CompressionPlanStep step = null;
            for (CompressionStepRun candidate : stepRuns) {
                if (!"pending".equals(candidate.status()) || started.contains(candidate.id())) {
                    continue;
                }
                CompressionPlanStep candidateStep = stepById(steps, candidate.stepId());
                if (candidateStep != null && ready(candidateStep, edges, stepRuns)) {
                    current = candidate;
                    step = candidateStep;
                    break;
                }
            }
            if (current == null || step == null) {
                break;
            }
            started.add(current.id());
            slots--;
            try {
                if ("TRANSFORM".equalsIgnoreCase(step.stepType())) {
                    CompressJobCreateCmd cmd = buildCommand(plan, steps, edges, stepRuns, step, current);
                    CompressionJob job = commandService.createForPlan(cmd, plan.id(), run.id(), current.id());
                    planRepository.updateStepRun(new CompressionStepRun(current.id(), tenantId,
                            current.runId(), current.stepId(), "queued", current.attempt(), 0,
                            job.getId(), null, null, null, OffsetDateTime.now(), null,
                            current.createdAt()));
                    log.info("[PLAN] step started run={} step={} job={} parallel={}/{}",
                            run.id(), step.stepKey(), job.getId(), activeCount + started.size(),
                            maxParallel);
                } else {
                    executeNonTransform(tenantId, run, steps, edges, stepRuns, step, current);
                    log.info("[PLAN] step executed run={} step={} parallel={}/{}",
                            run.id(), step.stepKey(), activeCount + started.size(), maxParallel);
                }
            } catch (Exception ex) {
                finishStep(current, "failed", ex.getMessage());
            }
        }
        if (!started.isEmpty() || activeCount > 0) {
            return;
        }
        boolean allSucceeded = stepRuns.stream().allMatch(s -> "succeeded".equals(s.status()));
        if (allSucceeded) {
            finishRun(run, "succeeded", null);
        } else {
            skipRemaining(tenantId, run.id(), stepRuns, -1L,
                    failedStep == null ? "no ready step" : failedStep.errorMessage());
            finishRun(run, "failed",
                    failedStep == null ? "no ready step" : failedStep.errorMessage());
        }
    }

    private void executeNonTransform(long tenantId, CompressionPlanRun run,
                                     List<CompressionPlanStep> steps, List<CompressionPlanEdge> edges,
                                     List<CompressionStepRun> stepRuns, CompressionPlanStep step,
                                     CompressionStepRun current) {
        String type = step.stepType().toUpperCase();
        if ("GATE".equals(type)) {
            evaluateGate(tenantId, run, steps, edges, stepRuns, step, current);
        } else if ("REGISTER".equals(type)) {
            registerArtifact(tenantId, run, steps, edges, stepRuns, step, current);
        } else if ("EVALUATE".equals(type)) {
            startEval(tenantId, run, steps, edges, stepRuns, step, current);
        } else {
            throw new BizException(ErrorCode.INVALID_PARAM, "unsupported step: " + step.stepKey());
        }
    }

    private void startEval(long tenantId, CompressionPlanRun run, List<CompressionPlanStep> steps,
                           List<CompressionPlanEdge> edges, List<CompressionStepRun> stepRuns,
                           CompressionPlanStep step, CompressionStepRun current) {
        Map<String, Object> params = params(step);
        Long artifactId = predecessorArtifact(steps, edges, stepRuns, step);
        if (artifactId == null) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_INVALID, "EVALUATE 缺少上游产物: " + step.stepKey());
        }
        Long evalTaskId = asLongValue(params.get("evalTaskId"));
        if (evalTaskId != null) {
            HttpEvalTaskClient.EvalTaskSnapshot snapshot = evalTaskClient.detail(evalTaskId);
            if (snapshot.artifactId() != null && !artifactId.equals(snapshot.artifactId())) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "evalTaskId 的 artifact 与上游产物不一致: " + evalTaskId);
            }
        } else {
            Long evalSetId = asLongValue(params.get("evalSetId"));
            Long inferenceInstanceId = asLongValue(params.get("inferenceInstanceId"));
            if (evalSetId == null || inferenceInstanceId == null) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "EVALUATE 需提供 evalTaskId 或 evalSetId+inferenceInstanceId: " + step.stepKey());
            }
            Double threshold = params.get("threshold") == null ? null
                    : Double.valueOf(String.valueOf(params.get("threshold")));
            String method = params.get("method") == null ? "exact" : String.valueOf(params.get("method"));
            HttpEvalTaskClient.EvalTaskSnapshot created = evalTaskClient.create(artifactId,
                    inferenceInstanceId, evalSetId, method, threshold,
                    "plan-" + step.stepKey() + "-eval");
            evalTaskId = created.id();
        }
        ObjectNode out = objectMapper.createObjectNode();
        out.put("evalTaskId", evalTaskId);
        out.put("artifact_id", artifactId);
        planRepository.updateStepRun(new CompressionStepRun(current.id(), tenantId,
                current.runId(), current.stepId(), "running", current.attempt(), 10,
                null, out.toString(), null, null, OffsetDateTime.now(), null, current.createdAt()));
        log.info("[PLAN] eval started run={} step={} evalTask={} artifact={}", current.runId(),
                step.stepKey(), evalTaskId, artifactId);
    }

    private void pollEval(long tenantId, CompressionPlanRun run, List<CompressionPlanStep> steps,
                          List<CompressionPlanEdge> edges, CompressionStepRun current,
                          CompressionPlanStep step) {
        Map<String, Object> params = params(step);
        long timeoutSeconds = params.get("evalTimeoutSeconds") == null ? 1800
                : Long.parseLong(String.valueOf(params.get("evalTimeoutSeconds")));
        if (current.startedAt() != null
                && Duration.between(current.startedAt(), OffsetDateTime.now()).getSeconds() > timeoutSeconds) {
            finishStep(current, "failed", "eval timeout after " + timeoutSeconds + "s");
            return;
        }
        Long evalTaskId = asLong(read(current.outputsJson()).path("evalTaskId"));
        if (evalTaskId == null) {
            finishStep(current, "failed", "EVALUATE 缺少 evalTaskId");
            return;
        }
        HttpEvalTaskClient.EvalTaskSnapshot snapshot = evalTaskClient.detail(evalTaskId);
        String status = snapshot.status() == null ? "" : snapshot.status().toLowerCase();
        if ("succeeded".equals(status)) {
            ObjectNode out = objectMapper.createObjectNode();
            Long artifactId = predecessorArtifact(steps, edges, stepRuns(tenantId, run), step);
            if (artifactId != null) {
                out.put("artifact_id", artifactId);
            }
            out.put("evalTaskId", evalTaskId);
            out.set("metrics", metrics(snapshot));
            planRepository.updateStepRun(new CompressionStepRun(current.id(), tenantId,
                    current.runId(), current.stepId(), "succeeded", current.attempt(), 100,
                    null, out.toString(), out.path("metrics").toString(), null,
                    current.startedAt(), OffsetDateTime.now(), current.createdAt()));
        } else if ("failed".equals(status) || "cancelled".equals(status)) {
            finishStep(current, "failed", "eval task " + status);
        }
    }

    private List<CompressionStepRun> stepRuns(long tenantId, CompressionPlanRun run) {
        return planRepository.listStepRuns(tenantId, run.id());
    }

    private void evaluateGate(long tenantId, CompressionPlanRun run,
                              List<CompressionPlanStep> steps, List<CompressionPlanEdge> edges,
                              List<CompressionStepRun> stepRuns, CompressionPlanStep step,
                              CompressionStepRun current) {
        CompressionStepRun predecessor = predecessorRun(steps, edges, stepRuns, step);
        JsonNode source = predecessor == null ? objectMapper.createObjectNode()
                : read(predecessor.outputsJson());
        JsonNode metrics = source.path("metrics");
        if ((metrics.isMissingNode() || !metrics.isObject())
                && predecessor != null && predecessor.metricsJson() != null) {
            metrics = read(predecessor.metricsJson());
        }
        Map<String, Object> params = params(step);
        boolean gateItemsEvaluated = false;
        Long qualityReportId = asLongValue(params.get("qualityReportId"));
        if (qualityReportId != null) {
            QualityReport report = qualityReportService.require(qualityReportId);
            if ("artifact".equalsIgnoreCase(report.getScopeType()) && report.getScopeId() != null
                    && predecessor != null) {
                Long artifactId = predecessorArtifact(steps, edges, stepRuns, step);
                if (artifactId != null && !artifactId.equals(report.getScopeId())) {
                    finishStep(current, "failed", "质量报告 artifact 与上游产物不一致");
                    return;
                }
            }
            String profile = params.get("profile") == null ? null : String.valueOf(params.get("profile"));
            if (profile != null && !profile.isBlank() && !profile.equals(report.getProfileRef())) {
                finishStep(current, "failed", "质量报告 profile 不匹配: " + report.getProfileRef());
                return;
            }
            JsonNode payload = read(report.getPayload());
            List<String> requestedCodes = gateItemCodes(params);
            JsonNode reportItems = payload.path("gate_items");
            if (reportItems.isArray()) {
                java.util.Set<String> presentCodes = new java.util.HashSet<>();
                for (JsonNode item : reportItems) {
                    presentCodes.add(item.path("code").asText());
                }
                for (String code : requestedCodes) {
                    if (!presentCodes.contains(code)) {
                        finishStep(current, "failed", "质量报告缺少门禁项: " + code);
                        return;
                    }
                }
                int required = 0;
                int blocked = 0;
                List<String> blockedCodes = new java.util.ArrayList<>();
                for (JsonNode item : reportItems) {
                    String code = item.path("code").asText();
                    boolean selected = requestedCodes.isEmpty()
                            ? item.path("required").asBoolean(false)
                            : requestedCodes.contains(code);
                    if (!selected) {
                        continue;
                    }
                    required++;
                    String status = item.path("status").asText("").toLowerCase();
                    if ("rejected".equals(status) || "failed".equals(status)
                            || "blocked".equals(status) || "missing".equals(status)) {
                        blocked++;
                        blockedCodes.add(code);
                    }
                }
                if (blocked > 0) {
                    finishStep(current, "failed", "质量门禁未通过: " + String.join(",", blockedCodes));
                    return;
                }
                ObjectNode summary = objectMapper.createObjectNode();
                summary.put("required", required);
                summary.put("blocked", 0);
                summary.put("profile", report.getProfileRef());
                summary.put("reportId", report.getId());
                if (!requestedCodes.isEmpty()) {
                    var codes = summary.putArray("gateItems");
                    requestedCodes.forEach(codes::add);
                }
                metrics = summary;
                source = summary;
                gateItemsEvaluated = true;
            } else if (!requestedCodes.isEmpty()) {
                finishStep(current, "failed", "质量报告缺少 gate_items");
                return;
            } else {
                metrics = payload;
                if (metrics.path("metrics").isObject()) {
                    metrics = metrics.path("metrics");
                }
                if (metrics.has("gatePassed")) {
                    source = objectMapper.createObjectNode().set("gatePassed", metrics.path("gatePassed"));
                }
            }
        }
        if (metrics.isMissingNode() || !metrics.isObject()) {
            metrics = source;
        }
        boolean requireGatePassed = !Boolean.FALSE.equals(params.get("requireGatePassed"));
        boolean gatePassed = !metrics.has("gatePassed") || metrics.path("gatePassed").asBoolean(true);
        if (!gateItemsEvaluated && requireGatePassed && !gatePassed) {
            finishStep(current, "failed", "gatePassed=false");
            return;
        }
        Map<String, Object> thresholds = asMap(params.get("thresholds"));
        if (gateItemsEvaluated) {
            // 质量中心 gate_items 已完成判定，不再要求 score 指标。
        } else if (!thresholds.isEmpty()) {
            for (Map.Entry<String, Object> entry : thresholds.entrySet()) {
                JsonNode metricNode = metrics.path(entry.getKey());
                if (!metricNode.isNumber()) {
                    finishStep(current, "failed", "缺少评测指标: " + entry.getKey());
                    return;
                }
                double min = Double.parseDouble(String.valueOf(entry.getValue()));
                if (metricNode.asDouble() < min) {
                    finishStep(current, "failed", entry.getKey() + "=" + metricNode.asDouble()
                            + " < " + min);
                    return;
                }
            }
        } else {
            String metric = String.valueOf(params.getOrDefault("metric", "score"));
            JsonNode valueNode = metrics.path(metric);
            if (valueNode.isMissingNode()) {
                valueNode = source.path(metric);
            }
            if (!valueNode.isNumber()) {
                finishStep(current, "failed", "缺少评测指标: " + metric);
                return;
            }
            double value = valueNode.asDouble();
            double min = params.containsKey("min") ? Double.parseDouble(String.valueOf(params.get("min")))
                    : Double.NEGATIVE_INFINITY;
            double max = params.containsKey("max") ? Double.parseDouble(String.valueOf(params.get("max")))
                    : Double.POSITIVE_INFINITY;
            if (value < min || value > max) {
                finishStep(current, "failed", metric + "=" + value + " 不在 [" + min + "," + max + "]");
                return;
            }
        }
        ObjectNode out = objectMapper.createObjectNode();
        if (source.has("artifact_id")) {
            out.set("artifact_id", source.path("artifact_id"));
        }
        out.set("metrics", metrics.deepCopy());
        planRepository.updateStepRun(new CompressionStepRun(current.id(), tenantId,
                current.runId(), current.stepId(), "succeeded", current.attempt(), 100,
                null, out.toString(), metrics.toString(), null, OffsetDateTime.now(),
                OffsetDateTime.now(), current.createdAt()));
    }

    private void registerArtifact(long tenantId, CompressionPlanRun run,
                                  List<CompressionPlanStep> steps, List<CompressionPlanEdge> edges,
                                  List<CompressionStepRun> stepRuns, CompressionPlanStep step,
                                  CompressionStepRun current) {
        Long artifactId = predecessorArtifact(steps, edges, stepRuns, step);
        if (artifactId == null) {
            finishStep(current, "failed", "REGISTER 缺少上游产物");
            return;
        }
        Map<String, Object> params = params(step);
        JsonNode evalSummary = predecessorMetrics(steps, edges, stepRuns, step);
        boolean validEvalSummary = evalSummary != null && evalSummary.isObject()
                && evalSummary.path("score").isNumber() && evalSummary.has("gatePassed");
        if (validEvalSummary) {
            artifactRegistrar.updateEvalSummary(artifactId, evalSummary.toString());
        }
        artifactRegistrar.updateModelCard(artifactId,
                modelCardJson(params, validEvalSummary ? evalSummary : null));
        String stage = params.get("stage") == null ? "STAGING" : String.valueOf(params.get("stage"));
        String promoted = artifactRegistrar.promote(artifactId, stage.toUpperCase());
        auditPort.record("plan.promote", run.planId(), Map.of("artifactId", artifactId,
                "stage", promoted));
        ObjectNode out = objectMapper.createObjectNode();
        out.put("artifact_id", artifactId);
        out.put("registered", true);
        out.put("stage", promoted);
        planRepository.updateStepRun(new CompressionStepRun(current.id(), tenantId,
                current.runId(), current.stepId(), "succeeded", current.attempt(), 100,
                null, out.toString(), out.toString(), null, OffsetDateTime.now(),
                OffsetDateTime.now(), current.createdAt()));
    }

    private JsonNode predecessorMetrics(List<CompressionPlanStep> steps,
                                        List<CompressionPlanEdge> edges,
                                        List<CompressionStepRun> stepRuns,
                                        CompressionPlanStep step) {
        CompressionStepRun predecessor = predecessorRun(steps, edges, stepRuns, step);
        if (predecessor == null) {
            return null;
        }
        if (predecessor.metricsJson() != null) {
            return read(predecessor.metricsJson());
        }
        JsonNode outputs = read(predecessor.outputsJson());
        return outputs.has("metrics") ? outputs.path("metrics") : outputs;
    }

    private String modelCardJson(Map<String, Object> params, JsonNode evalSummary) {
        ObjectNode card = objectMapper.createObjectNode();
        card.put("schemaVersion", 1);
        card.put("intendedUse", valueOr(params.get("intendedUse"), "私有化模型推理与业务验证"));
        card.put("outOfScope", valueOr(params.get("outOfScope"), "高风险自动决策、医疗/法律等需人工复核场景"));
        card.put("trainingData", valueOr(params.get("trainingData"), "源基模与压缩校准集，详见源模型说明"));
        card.put("limitations", valueOr(params.get("limitations"), "压缩可能引入精度损失，请在目标业务集复测"));
        card.put("license", valueOr(params.get("license"), "继承源模型许可证"));
        if (evalSummary != null && evalSummary.isObject()) {
            card.set("evalSummary", evalSummary);
        }
        Object custom = params.get("modelCard");
        if (custom instanceof Map<?, ?> map) {
            map.forEach((k, v) -> card.set(String.valueOf(k), objectMapper.valueToTree(v)));
            card.put("schemaVersion", 1);
        }
        return card.toString();
    }

    private String valueOr(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
    }

    private JsonNode metrics(HttpEvalTaskClient.EvalTaskSnapshot snapshot) {
        ObjectNode metrics = objectMapper.createObjectNode();
        if (snapshot.score() != null) {
            metrics.put("score", snapshot.score());
        }
        if (snapshot.gatePassed() != null) {
            metrics.put("gatePassed", snapshot.gatePassed());
        }
        if (snapshot.metricsJson() != null && !snapshot.metricsJson().isBlank()) {
            metrics.set("result", read(snapshot.metricsJson()));
        }
        return metrics;
    }

    static List<String> gateItemCodes(Map<String, Object> params) {
        Object value = params.containsKey("gateItems") ? params.get("gateItems") : params.get("gate_items");
        List<String> codes = new java.util.ArrayList<>();
        if (value instanceof java.util.Collection<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> map && map.get("code") != null) {
                    codes.add(String.valueOf(map.get("code")));
                } else if (item != null) {
                    codes.add(String.valueOf(item));
                }
            }
        } else if (value instanceof String text && !text.isBlank()) {
            for (String code : text.split(",")) {
                if (!code.isBlank()) {
                    codes.add(code.trim());
                }
            }
        }
        return codes;
    }

    private Map<String, Object> params(CompressionPlanStep step) {
        return objectMapper.convertValue(read(step.paramsJson()), Map.class);
    }

    private CompressionPlanStep stepById(List<CompressionPlanStep> steps, Long id) {
        return steps.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
    }

    private boolean ready(CompressionPlanStep step, List<CompressionPlanEdge> edges,
                          List<CompressionStepRun> stepRuns) {
        Set<Long> predecessors = new HashSet<>();
        for (CompressionPlanEdge edge : edges) {
            if (edge.toStepId().equals(step.id())) {
                predecessors.add(edge.fromStepId());
            }
        }
        if (predecessors.isEmpty()) {
            return true;
        }
        for (Long id : predecessors) {
            CompressionStepRun run = stepRuns.stream()
                    .filter(r -> r.stepId().equals(id)).findFirst().orElse(null);
            if (run == null) {
                return false;
            }
            String condition = edges.stream()
                    .filter(e -> e.toStepId().equals(step.id()) && e.fromStepId().equals(id))
                    .map(CompressionPlanEdge::condition).findFirst().orElse("always");
            boolean failureBranch = "on_failure".equalsIgnoreCase(condition)
                    || "on_fail".equalsIgnoreCase(condition);
            boolean ok = failureBranch
                    ? "failed".equals(run.status()) || "cancelled".equals(run.status())
                    : "succeeded".equals(run.status());
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private CompressionStepRun predecessorRun(List<CompressionPlanStep> steps,
                                              List<CompressionPlanEdge> edges,
                                              List<CompressionStepRun> stepRuns,
                                              CompressionPlanStep step) {
        Map<String, Object> params = params(step);
        String sourceKey = params.get("sourceStepKey") == null ? null
                : String.valueOf(params.get("sourceStepKey"));
        for (CompressionPlanEdge edge : edges) {
            if (!edge.toStepId().equals(step.id())) {
                continue;
            }
            CompressionPlanStep from = stepById(steps, edge.fromStepId());
            if (sourceKey != null && !sourceKey.isBlank()
                    && (from == null || !sourceKey.equals(from.stepKey()))) {
                continue;
            }
            for (CompressionStepRun run : stepRuns) {
                if (run.stepId().equals(edge.fromStepId())) {
                    return run;
                }
            }
        }
        return null;
    }

    private Long predecessorArtifact(List<CompressionPlanStep> steps,
                                     List<CompressionPlanEdge> edges,
                                     List<CompressionStepRun> stepRuns,
                                     CompressionPlanStep step) {
        Map<String, Object> params = params(step);
        String sourceKey = params.get("sourceStepKey") == null ? null
                : String.valueOf(params.get("sourceStepKey"));
        CompressionStepRun predecessor = null;
        for (CompressionPlanEdge edge : edges) {
            if (!edge.toStepId().equals(step.id())) {
                continue;
            }
            CompressionPlanStep from = stepById(steps, edge.fromStepId());
            if (sourceKey != null && !sourceKey.isBlank()
                    && (from == null || !sourceKey.equals(from.stepKey()))) {
                continue;
            }
            predecessor = stepRuns.stream()
                    .filter(r -> r.stepId().equals(edge.fromStepId())).findFirst().orElse(null);
            if (predecessor != null) {
                break;
            }
        }
        if (predecessor == null) {
            return null;
        }
        return asLong(read(predecessor.outputsJson()).path("artifact_id"));
    }

    private CompressJobCreateCmd buildCommand(CompressionPlan plan, List<CompressionPlanStep> steps,
                                                List<CompressionPlanEdge> edges,
                                                List<CompressionStepRun> stepRuns,
                                                CompressionPlanStep step,
                                                CompressionStepRun current) {
        JsonNode inputs = read(plan.inputsJson());
        Long sourceArtifactId = asLong(inputs.path("sourceArtifactId"));
        Long sourceModelId = asLong(inputs.path("sourceModelId"));
        Long predecessorArtifactId = predecessorArtifact(steps, edges, stepRuns, step);
        boolean hasPredecessor = edges.stream().anyMatch(e -> e.toStepId().equals(step.id()));
        if (hasPredecessor) {
            if (predecessorArtifactId == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "上游步骤没有可用产物: "
                        + step.stepKey());
            }
            sourceArtifactId = predecessorArtifactId;
            sourceModelId = null;
        }
        CompressMethod method = CompressMethod.fromWire(step.subtype());
        TargetQuant target = method == CompressMethod.GGUF ? TargetQuant.Q4_K_M
                : method == CompressMethod.PRUNE ? null : TargetQuant.INT4;
        Map<String, Object> config = objectMapper.convertValue(read(step.paramsJson()), Map.class);
        config.remove("sourceStepKey");
        return new CompressJobCreateCmd(plan.name() + "-" + step.stepKey(), sourceModelId,
                sourceArtifactId, method, target, asLong(inputs.path("calibrationDatasetId")),
                config, null, false);
    }

    private boolean retryable(CompressionPlanStep step, CompressionStepRun stepRun) {
        if ("cancelled".equals(stepRun.status())) {
            return false;
        }
        int maxAttempts = params(step).get("maxAttempts") == null ? 1
                : Integer.parseInt(String.valueOf(params(step).get("maxAttempts")));
        if (stepRun.attempt() + 1 >= Math.max(1, maxAttempts)) {
            return false;
        }
        String type = step.stepType() == null ? "" : step.stepType().toUpperCase();
        return "TRANSFORM".equals(type) || "EVALUATE".equals(type);
    }

    private Map<String, Object> asMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return Map.of();
        }
        Map<String, Object> out = new java.util.HashMap<>();
        raw.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private void finishStep(CompressionStepRun stepRun, String status, String error) {
        planRepository.updateStepRun(new CompressionStepRun(stepRun.id(), stepRun.tenantId(),
                stepRun.runId(), stepRun.stepId(), status, stepRun.attempt(), stepRun.progress(),
                stepRun.jobId(), stepRun.outputsJson(), stepRun.metricsJson(), error,
                stepRun.startedAt(), OffsetDateTime.now(), stepRun.createdAt()));
    }

    private void skipRemaining(long tenantId, long runId, List<CompressionStepRun> stepRuns,
                               Long currentId, String error) {
        for (CompressionStepRun stepRun : stepRuns) {
            if (!stepRun.id().equals(currentId) && !isTerminal(stepRun.status())) {
                planRepository.updateStepRun(new CompressionStepRun(stepRun.id(), tenantId,
                        runId, stepRun.stepId(), "skipped", stepRun.attempt(), stepRun.progress(),
                        stepRun.jobId(), stepRun.outputsJson(), stepRun.metricsJson(), error,
                        stepRun.startedAt(), OffsetDateTime.now(), stepRun.createdAt()));
            }
        }
    }

    private void finishRun(CompressionPlanRun run, String status, String error) {
        planRepository.updateRun(new CompressionPlanRun(run.id(), run.tenantId(), run.planId(),
                status, run.profileHash(), run.triggeredBy(), run.startedAt(),
                OffsetDateTime.now(), error, run.createdAt()));
        planRepository.updatePlanStatus(run.tenantId(), run.planId(), status);
        if ("succeeded".equals(status) || "failed".equals(status)) {
            notificationPort.planFinished(run.tenantId(), run.triggeredBy(), run.planId(),
                    status, error);
        }
    }

    private static boolean isTerminal(String status) {
        return "succeeded".equals(status) || "failed".equals(status)
                || "cancelled".equals(status) || "skipped".equals(status);
    }

    private JsonNode read(String json) {
        if (json == null || json.isBlank()) return objectMapper.createObjectNode();
        try {
            return objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static Long asLong(JsonNode node) {
        return node == null || node.isNull() || node.isMissingNode() ? null : node.asLong();
    }

    private static Long asLongValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.valueOf(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
