/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.training.adapter.web.dto.HyperparamsPatchRequest;
import com.maas.training.adapter.web.dto.TrainingJobCreateRequest;
import com.maas.training.adapter.web.dto.TrainingJobQueryRequest;
import com.maas.training.adapter.web.dto.TrainingJobResponse;
import com.maas.training.adapter.web.dto.TrainingCheckpointResponse;
import com.maas.training.adapter.web.dto.TrainingMetricsResponse;
import com.maas.training.adapter.web.dto.TrainingRuntimeResponse;
import com.maas.training.app.dto.TrainingJobCreateCmd;
import com.maas.training.app.dto.TrainingJobPageQuery;
import com.maas.training.app.service.TrainingJobCommandService;
import com.maas.training.app.service.TrainingJobDispatchService;
import com.maas.training.app.service.TrainingJobDraftService;
import com.maas.training.app.service.RuntimeImageService;
import com.maas.training.app.service.TrainingJobValidationService;
import com.maas.training.app.service.TrainingCheckpointService;
import com.maas.training.app.service.TrainingJobQueryService;
import com.maas.training.app.service.TrainingMetricsService;
import com.maas.training.app.service.TrainingJobLogService;
import com.maas.training.app.service.TrainingJobStateEventQueryService;
import com.maas.training.app.port.JobLifecyclePort;
import com.maas.training.adapter.web.dto.TrainingJobStateEventResponse;
import com.maas.training.adapter.web.dto.TrainingJobLogResponse;
import com.maas.training.adapter.web.dto.TrainingSettingsRequest;
import com.maas.training.adapter.web.dto.TrainingJobUpdateRequest;
import com.maas.training.adapter.web.dto.TrainerRecipeResponse;
import com.maas.training.app.service.TrainerCatalogQueryService;
import com.maas.training.app.service.TrainerRecipeService;
import com.maas.training.app.support.JobTransitionContext;
import com.maas.training.adapter.web.dto.ResolveImageRequest;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 训练任务接口。
 *
 * <p>分层：adapter/web。仅做参数校验与协议转换；创建时在 app 层跨服务校验引用。</p>
 */
@Tag(name = "训练编排", description = "训练任务的创建、查询、取消")
@RestController
@RequestMapping("/api/v1/training-jobs")
@RequirePermission(module = "training", action = "read")
public class TrainingJobController {

    private final TrainingJobCommandService commandService;
    private final TrainingJobQueryService queryService;
    private final TrainingMetricsService metricsService;
    private final TrainingRuntimeStore runtimeStore;
    private final TrainingCheckpointService checkpointService;
    private final TrainingJobLogService jobLogService;
    private final TrainingJobStateEventQueryService stateEventQueryService;
    private final JobLifecyclePort lifecyclePort;
    private final TrainerCatalogQueryService trainerCatalogQueryService;
    private final TrainerRecipeService trainerRecipeService;
    private final NodeJobClient nodeJobClient;
    private final TrainingJobDraftService draftService;
    private final RuntimeImageService runtimeImageService;
    private final TrainingJobValidationService validationService;
    private final TrainingJobDispatchService dispatchService;

    public TrainingJobController(TrainingJobCommandService commandService,
                                 TrainingJobQueryService queryService,
                                 TrainingMetricsService metricsService,
                                 TrainingRuntimeStore runtimeStore,
                                 TrainingCheckpointService checkpointService,
                                 TrainingJobLogService jobLogService,
                                 TrainingJobStateEventQueryService stateEventQueryService,
                                 JobLifecyclePort lifecyclePort,
                                 TrainerCatalogQueryService trainerCatalogQueryService,
                                 TrainerRecipeService trainerRecipeService,
                                 NodeJobClient nodeJobClient,
                                 TrainingJobDraftService draftService,
                                 RuntimeImageService runtimeImageService,
                                 TrainingJobValidationService validationService,
                                 TrainingJobDispatchService dispatchService) {
        this.commandService = commandService;
        this.queryService = queryService;
        this.metricsService = metricsService;
        this.runtimeStore = runtimeStore;
        this.checkpointService = checkpointService;
        this.jobLogService = jobLogService;
        this.stateEventQueryService = stateEventQueryService;
        this.lifecyclePort = lifecyclePort;
        this.trainerCatalogQueryService = trainerCatalogQueryService;
        this.trainerRecipeService = trainerRecipeService;
        this.nodeJobClient = nodeJobClient;
        this.draftService = draftService;
        this.runtimeImageService = runtimeImageService;
        this.validationService = validationService;
        this.dispatchService = dispatchService;
    }

    /**
     * 只读校验训练配置（不落库）。
     *
     * @param request 创建请求（同创建）
     * @return 逐项校验结果
     */
    @Operation(summary = "校验训练配置", description = "只读校验基模/数据集/子集/变体/超参/输出/在线节点，不创建任务")
    @RequirePermission(module = "training", action = "create")
    @PostMapping("/validate")
    public Result<List<com.maas.training.adapter.web.dto.TrainingValidationIssue>> validate(
            @Valid @RequestBody TrainingJobCreateRequest request) {
        return Result.ok(validationService.validate(request));
    }

    /**
     * 训练运行时镜像候选（交付物⑧ R1：静态优先 + 动态兜底）。
     *
     * @param platform 计算平台（cuda/rocm/cann/xpu/cpu/auto，可空）
     * @return 候选视图
     */
    @Operation(summary = "训练运行时镜像候选")
    @GetMapping("/runtime-images")
    public Result<RuntimeImageService.RuntimeImagesView> runtimeImages(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String platform,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String arch) {
        return Result.ok(runtimeImageService.list(platform, arch));
    }

    /**
     * 触发运行时镜像构建（交付物⑧ R2）。
     *
     * @param req vendor/content/repository/version/nodeId
     * @return buildId 与目标镜像名（image）
     */
    @Operation(summary = "构建训练运行时镜像")
    @RequirePermission(module = "training", action = "create")
    @PostMapping("/runtime-images/build")
    public Result<java.util.Map<String, String>> buildRuntimeImage(@RequestBody java.util.Map<String, String> req) {
        String spec = runtimeImageService.buildSpec(req.get("vendor"), req.get("content"),
                req.get("repository"), req.get("version"), req.get("arch"));
        String buildId = runtimeImageService.triggerBuild(spec, req.get("nodeId"));
        String image = runtimeImageService.builtImage(req.get("vendor"), req.get("content"),
                req.get("repository"), req.get("version"));
        return Result.ok(java.util.Map.of("buildId", buildId, "image", image));
    }

    /**
     * 运行时镜像构建进度（透传镜像服务）。
     *
     * @param buildId 构建任务 ID
     * @return 构建任务详情
     */
    @Operation(summary = "运行时镜像构建详情")
    @GetMapping("/runtime-images/builds/{buildId}")
    public Result<com.fasterxml.jackson.databind.JsonNode> runtimeImageBuild(
            @PathVariable String buildId) {
        return Result.ok(runtimeImageService.buildDetail(buildId));
    }

    /**
     * 运行时镜像构建增量事件。
     *
     * @param buildId 构建任务 ID
     * @param after   上次事件 ID
     * @param limit   条数
     * @return 事件列表
     */
    @Operation(summary = "运行时镜像构建事件")
    @GetMapping("/runtime-images/builds/{buildId}/events")
    public Result<com.fasterxml.jackson.databind.JsonNode> runtimeImageBuildEvents(
            @PathVariable String buildId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") long after,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "50") int limit) {
        return Result.ok(runtimeImageService.buildEvents(buildId, after, limit));
    }

    /**
     * 查询当前用户训练草稿（服务端，跨端同步）。
     *
     * @return 草稿（payload 可为 null）
     */
    @Operation(summary = "查询训练草稿")
    @GetMapping("/drafts/current")
    public Result<TrainingJobDraftService.DraftView> currentDraft() {
        return Result.ok(draftService.current());
    }

    /**
     * 保存当前用户训练草稿。
     *
     * @param payload 向导表单 JSON
     * @return 空
     */
    @Operation(summary = "保存训练草稿")
    @org.springframework.web.bind.annotation.PutMapping("/drafts/current")
    public Result<Void> saveDraft(@RequestBody com.fasterxml.jackson.databind.JsonNode payload) {
        draftService.save(payload);
        return Result.ok(null);
    }

    /**
     * 删除当前用户训练草稿。
     *
     * @return 空
     */
    @Operation(summary = "删除训练草稿")
    @org.springframework.web.bind.annotation.DeleteMapping("/drafts/current")
    public Result<Void> clearDraft() {
        draftService.clear();
        return Result.ok(null);
    }

    /**
     * 创建训练任务。
     *
     * @param request 创建请求
     * @return 新建任务（status=pending）
     */
    @Operation(summary = "创建训练任务", description = "校验基模/数据集及模态后创建；同名同参幂等复用")
    @RequirePermission(module = "training", action = "create")
    @PostMapping
    public Result<TrainingJobResponse> create(@Valid @RequestBody TrainingJobCreateRequest request) {
        TrainingJob job = commandService.create(new TrainingJobCreateCmd(
                request.name(), request.baseModelId(), request.datasetId(),
                parseMethod(request.method()), request.hyperparams(), request.priority(),
                request.nodeId(), request.imageOverride(), request.resourcePool(), request.gpuType(), request.gpuCount(), request.backend(), request.nodeCount(),
                request.trainerId(), request.maxRetries(), request.autoRetry(), request.heartbeatSeconds(),
                request.resumeFrom(), request.description(), request.tags(), request.baseModelVariant(),
                request.validationDatasetId(), request.testDatasetId(),
                request.trainSubsetId(), request.validationSubsetId(), request.testSubsetId(),
                request.outputName(), request.outputPath(),
                request.trainSplit(), request.validationSplit(), request.testSplit()));
        return Result.ok(TrainingJobWebAssembler.toResponse(job, tenantId()));
    }

    /**
     * 分页查询训练任务。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询训练任务", description = "支持关键字、方法、状态筛选")
    @GetMapping
    public Result<PageResult<TrainingJobResponse>> page(@Valid TrainingJobQueryRequest request) {
        TrainingJobPageQuery query = new TrainingJobPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()),
                request.keyword(), parseMethod(request.method()), parseStatus(request.status()),
                parseStatuses(request.statuses()));
        PageResult<TrainingJob> page = queryService.page(query);
        List<TrainingJobResponse> records = page.records().stream()
                .map(job -> TrainingJobWebAssembler.toResponse(job, tenantId()))
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询训练任务详情。
     *
     * @param id 任务 ID
     * @return 任务详情
     */
    @Operation(summary = "按名称查询训练任务")
    @GetMapping("/by-name")
    public Result<TrainingJobResponse> byName(@RequestParam String name) {
        return Result.ok(commandService.findByName(name)
                .map(j -> TrainingJobWebAssembler.toResponse(j, tenantId())).orElse(null));
    }

    @Operation(summary = "查询训练任务详情", description = "按 ID 查询")
    @GetMapping("/{id}")
    public Result<TrainingJobResponse> detail(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(queryService.detail(id), tenantId()));
    }

    /**
     * 查询训练完整指标（解析产物 training_metrics.jsonl）。
     *
     * @param id 任务 ID
     * @return 指标响应（不可用时 available=false）
     */
    @Operation(summary = "查询训练完整指标", description = "从产物 training_metrics.jsonl 解析逐 step 指标")
    @GetMapping("/{id}/metrics")
    public Result<TrainingMetricsResponse> metrics(
            @Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(metricsService.metrics(id));
    }

    /**
     * 查询训练运行时进度（实时阶段/指标点/日志）。
     *
     * @param id 任务 ID
     * @return 运行时快照（无实时数据时 available=false）
     */
    /**
     * 查询训练检查点列表。
     *
     * @param id 任务 ID
     * @return 检查点列表（step 倒序）
     */
    @Operation(summary = "查询训练检查点", description = "DB 优先（毫秒级）；sync=true 时先从产物扫描回填")
    @GetMapping("/{id}/checkpoints")
    public Result<List<TrainingCheckpointResponse>> checkpoints(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @Parameter(description = "是否先从产物扫描回填") @RequestParam(defaultValue = "false") boolean sync) {
        if (sync) {
            checkpointService.sync(id);
        }
        return Result.ok(checkpointService.list(id));
    }

    @Operation(summary = "从产物扫描回填检查点", description = "扫描 output/checkpoints/step_* 清单并幂等 upsert（兼容历史产物）")
    @PostMapping("/{id}/checkpoints/sync")
    public Result<TrainingCheckpointService.SyncSummary> syncCheckpoints(
            @Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(checkpointService.sync(id));
    }

    @Operation(summary = "清理失效检查点", description = "删除存储已缺失的检查点记录，并修复 latest 指针")
    @RequirePermission(module = "training", action = "update")
    @DeleteMapping("/{id}/checkpoints/stale")
    public Result<Integer> cleanupStaleCheckpoints(
            @Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(checkpointService.cleanupStale(id));
    }

    @Operation(summary = "续跑暂停任务", description = "仅 paused：PAUSED→QUEUED，从最近检查点继续")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/resume")
    public Result<TrainingJobResponse> resume(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(lifecyclePort.resume(id), tenantId()));
    }

    @Operation(summary = "手动重试失败任务", description = "仅 failed：FAILED→QUEUED，重试计数 +1 并重新派发")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/retry")
    public Result<TrainingJobResponse> retry(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(lifecyclePort.retry(id), tenantId()));
    }

    @Operation(summary = "放弃失败任务", description = "仅 failed：FAILED→ABANDONED（终态）")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/abandon")
    public Result<TrainingJobResponse> abandon(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(lifecyclePort.abandon(id), tenantId()));
    }

    @Operation(summary = "人工复活已放弃任务", description = "仅 abandoned：ABANDONED→QUEUED，重置重试计数并重新派发")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/revive")
    public Result<TrainingJobResponse> revive(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(lifecyclePort.revive(id), tenantId()));
    }

    @Operation(summary = "训练配方清单", description = "trainers.yaml，供创建/编辑动态渲染")
    @RequirePermission(module = "training", action = "read")
    @GetMapping("/trainers")
    public Result<List<TrainerRecipeResponse>> trainers() {
        return Result.ok(trainerCatalogQueryService.list());
    }

    @Operation(summary = "解析运行时镜像", description = "按配方 + 节点 vendor 解析容器镜像（创建预览）")
    @RequirePermission(module = "training", action = "read")
    @PostMapping("/resolve-image")
    public Result<Map<String, Object>> resolveImage(@RequestBody ResolveImageRequest request) {
        String vendor = request.nodeId() == null ? "" : nodeJobClient.vendorOf(request.nodeId());
        TrainerRecipeService.ImageResolution r =
                trainerRecipeService.resolveImage(request.method(), request.trainerId(), vendor, request.arch());
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("image", r.image() == null ? "" : r.image());
        body.put("vendor", r.vendor());
        body.put("reason", r.reason());
        return Result.ok(body);
    }

    @Operation(summary = "编辑训练任务", description = "轻量字段任意非终态；调度字段仅未启动/暂停/失败")
    @RequirePermission(module = "training", action = "update")
    @org.springframework.web.bind.annotation.PatchMapping("/{id}")
    public Result<TrainingJobResponse> update(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @RequestBody TrainingJobUpdateRequest request) {
        TrainingJob job = JobTransitionContext.as("operator", () -> commandService.update(id, request));
        return Result.ok(TrainingJobWebAssembler.toResponse(job, tenantId()));
    }

    @Operation(summary = "更新任务运行期设置", description = "autoRetry / heartbeatSeconds，仅非终态")
    @RequirePermission(module = "training", action = "update")
    @org.springframework.web.bind.annotation.PatchMapping("/{id}/settings")
    public Result<TrainingJobResponse> updateSettings(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @RequestBody TrainingSettingsRequest request) {
        TrainingJob job = commandService.updateSettings(id, request.autoRetry(), request.heartbeatSeconds());
        return Result.ok(TrainingJobWebAssembler.toResponse(job, tenantId()));
    }

    @Operation(summary = "查询任务状态事件", description = "状态转换审计（ADR-0009 P5）")
    @RequirePermission(module = "training", action = "read")
    @GetMapping("/{id}/events")
    public Result<PageResult<TrainingJobStateEventResponse>> events(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @Parameter(description = "页码") @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") Integer page,
            @Parameter(description = "每页") @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") Integer size) {
        return Result.ok(stateEventQueryService.page(id, pageOrDefault(page), sizeOrDefault(size)));
    }

    @Operation(summary = "查询训练日志（持久化）", description = "按关键字分页查询 training_job_log")
    @RequirePermission(module = "training", action = "read")
    @GetMapping("/{id}/logs")
    public Result<PageResult<TrainingJobLogResponse>> logs(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @Parameter(description = "页码") @org.springframework.web.bind.annotation.RequestParam(defaultValue = "1") Integer page,
            @Parameter(description = "每页") @org.springframework.web.bind.annotation.RequestParam(defaultValue = "200") Integer size,
            @Parameter(description = "关键字") @org.springframework.web.bind.annotation.RequestParam(required = false) String keyword) {
        PageResult<com.maas.training.domain.vo.TrainingJobLogView> logs =
                jobLogService.pageLogs(String.valueOf(id), pageOrDefault(page), sizeOrDefault(size), keyword);
        return Result.ok(PageResult.of(logs.page(), logs.size(), logs.total(), logs.records().stream()
                .map(l -> new TrainingJobLogResponse(l.time(), l.level(), l.message()))
                .toList()));
    }

    @Operation(summary = "查询训练运行时进度", description = "实时阶段/逐 step 指标/运行日志（内存）")
    @GetMapping("/{id}/runtime")
    public Result<TrainingRuntimeResponse> runtime(
            @Parameter(description = "任务 ID") @PathVariable Long id) {
        TrainingJob job = queryService.detail(id); // 校验任务存在（不存在抛 40400）
        return Result.ok(runtimeStore.snapshot(String.valueOf(id))
                .map(snapshot -> new TrainingRuntimeResponse(
                        id, true, snapshot.phase(), snapshot.progress(), snapshot.step(),
                        snapshot.total(), snapshot.metrics(),
                        snapshot.points().stream().map(p -> new TrainingRuntimeResponse.MetricPoint(
                                p.step(), p.epoch(), p.loss(), p.learningRate(), p.gradNorm())).toList(),
                        snapshot.logs().stream().map(l -> new TrainingRuntimeResponse.LogLine(
                                l.time(), l.level(), l.message())).toList()))
                .orElseGet(() -> persistedRuntime(job)));   // 内存无快照：回退持久化日志
    }

    /** 内存快照缺失时，用持久化日志构造运行时视图（P3 增强）。 */
    private TrainingRuntimeResponse persistedRuntime(TrainingJob job) {
        List<TrainingRuntimeResponse.LogLine> logs = jobLogService.recent(String.valueOf(job.getId()), 500).stream()
                .map(po -> new TrainingRuntimeResponse.LogLine(po.getTs(), po.getLevel(), po.getMessage())).toList();
        int progress = job.getProgress() == null ? 0 : job.getProgress();
        return new TrainingRuntimeResponse(job.getId(), !logs.isEmpty() || progress > 0,
                job.getStatus() == null ? null : job.getStatus().wire(), progress,
                null, null, null, List.of(), logs);
    }

    /**
     * 请求手动保存检查点。
     *
     * @param id 任务 ID
     * @return 空结果
     */
    @Operation(summary = "手动保存检查点", description = "向运行时下发 save_checkpoint 指令（仅运行中）")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/save-checkpoint")
    public Result<Void> saveCheckpoint(@Parameter(description = "任务 ID") @PathVariable Long id) {
        commandService.saveCheckpoint(id);
        return Result.ok();
    }

    /**
     * 暂停训练任务（优雅停止并释放显存，任务置 paused，可从检查点续跑）。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     */
    @Operation(summary = "从检查点续训", description = "复制原任务参数新建任务，resumeFrom=检查点（step 省略=最新）")
    @RequirePermission(module = "training", action = "create")
    @PostMapping({"/{id}/resume-from", "/{id}/fork-from-checkpoint"})
    public Result<TrainingJobResponse> resumeFrom(
            @Parameter(description = "原任务 ID") @PathVariable Long id,
            @Parameter(description = "检查点 step（空=最新）") @RequestParam(required = false) Integer step) {
        return Result.ok(TrainingJobWebAssembler.toResponse(
                commandService.resumeFromCheckpoint(id, step), tenantId()));
    }

    @Operation(summary = "暂停训练任务", description = "运行时优雅停止并释放显存，任务置 paused（非终态）")
    @RequirePermission(module = "training", action = "update")
    @PostMapping("/{id}/pause")
    public Result<TrainingJobResponse> pause(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @Parameter(description = "暂停模式 freeze|checkpoint（空=按资源自动）") @RequestParam(required = false) String mode) {
        return Result.ok(TrainingJobWebAssembler.toResponse(commandService.pause(id, mode), tenantId()));
    }

    /**
     * 动态调整学习率（运行中容器化任务；安全子集 learning_rate）。
     *
     * @param id      任务 ID
     * @param request 调整请求
     * @return 更新后的任务
     */
    @Operation(summary = "动态调整学习率", description = "运行中容器化任务；安全子集 learning_rate")
    @RequirePermission(module = "training", action = "update")
    @PatchMapping("/{id}/hyperparams")
    public Result<TrainingJobResponse> updateHyperparams(
            @Parameter(description = "任务 ID") @PathVariable Long id,
            @Valid @RequestBody HyperparamsPatchRequest request) {
        return Result.ok(TrainingJobWebAssembler.toResponse(
                commandService.updateHyperparams(id, request.learningRate()), tenantId()));
    }

    /**
     * 取消训练任务。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     */
    @Operation(summary = "取消训练任务", description = "非终态任务置 cancelled")
    @RequirePermission(module = "training", action = "delete")
    @PostMapping("/{id}/cancel")
    public Result<TrainingJobResponse> cancel(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(TrainingJobWebAssembler.toResponse(commandService.cancel(id), tenantId()));
    }

    /** 当前请求租户。 */
    private long tenantId() {
        return TenantContext.getTenantId();
    }

    /** 页码默认 1。 */
    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    /** 每页默认 20。 */
    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    /**
     * 查询任务最近一次准入决策。
     *
     * @param id 任务 ID
     * @return 最近一次决策；无记录时 data 为空
     */
    @Operation(summary = "查询任务准入决策", description = "返回最近一次 GPU/CPU/内存/磁盘准入结果与原因")
    @GetMapping("/{id}/admission")
    public Result<TrainingJobDispatchService.AdmissionDecision> admission(@PathVariable Long id) {
        return Result.ok(dispatchService.admissionDecision(id));
    }

    /**
     * 查询节点资源水位与准入阈值。
     *
     * @param nodeId 节点 ID
     * @return 容量快照与保留阈值
     */
    @Operation(summary = "查询节点资源水位", description = "返回节点 CPU/内存/磁盘快照与 管理面保留阈值")
    @GetMapping("/admission/resources")
    public Result<Map<String, Object>> admissionResources(@RequestParam String nodeId) {
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("nodeId", nodeId);
        out.put("capacity", nodeJobClient.capacityOf(nodeId));
        TrainingJobDispatchService.AdmissionPolicy policy = dispatchService.admissionPolicy();
        out.put("controlCpu", policy.controlCpu());
        out.put("controlMemoryMib", policy.controlMemoryMib());
        out.put("diskMinFreeMib", policy.diskMinFreeMib());
        return Result.ok(out);
    }

    /** 解析训练方法；非法 40000。 */
    private TrainingMethod parseMethod(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TrainingMethod.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法训练方法: " + value);
        }
    }

    /** 解析状态；非法 40000。 */
    /** 解析状态集合（分组筛选）。 */
    private List<JobStatus> parseStatuses(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<JobStatus> list = new java.util.ArrayList<>();
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                list.add(JobStatus.fromWire(v.trim()));
            }
        }
        return list;
    }

    private JobStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return JobStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }
}
