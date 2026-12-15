/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.result.Result;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.web.security.RequirePermission;
import com.maas.common.web.security.UserContext;
import com.maas.serving.adapter.web.dto.ImageGenFavoriteRequest;
import com.maas.serving.adapter.web.dto.ImageGenerationRequest;
import com.maas.serving.adapter.web.dto.ImageGenQueueStatusResponse;
import com.maas.serving.adapter.web.dto.ImageGenSnapshotResponse;
import com.maas.serving.adapter.web.dto.ImageGenTaskBatchDeleteRequest;
import com.maas.serving.adapter.web.dto.ImageGenTaskBatchDeleteResponse;
import com.maas.serving.adapter.web.dto.ImageGenTaskResponse;
import com.maas.serving.adapter.web.dto.ImageGenSourceResponse;
import com.maas.serving.domain.entity.ImageGenTaskSource;
import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.adapter.web.dto.ImageGenWorkerView;
import com.maas.serving.app.dto.ImageGenTaskCreateCmd;
import com.maas.serving.app.service.ImageGenDispatchService;
import com.maas.serving.app.service.ImageGenQueueStatusService;
import com.maas.serving.app.service.ConsoleQuotaService;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.app.service.ImageGenSnapshotService;
import com.maas.serving.app.service.ImageGenSourceService;
import com.maas.serving.app.service.ImageGenConditionService;
import com.maas.serving.app.service.ImageGenTaskSettlementService;
import com.maas.serving.domain.port.ImageGenCommandPort;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.domain.port.ModelServiceAuditPort;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import com.maas.serving.domain.vo.ImageGenStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 文生图任务接口（ADR-0018）。
 *
 * <p>分层：adapter/web。异步提交，状态由 imagegen_task 唯一维护。</p>
 */
@Tag(name = "图像生成任务", description = "文生图异步任务提交、查询、取消与队列状态")
@RestController
@RequestMapping("/api/v1/imagegen")
@RequirePermission(module = "imagegen", action = "read")
public class ImageGenTaskController {

    private final ImageGenTaskService taskService;
    private final ImageGenQueueStatusService queueStatusService;
    private final ImageGenDispatchService dispatchService;
    private final MinioTemplate minio;
    private final ConsoleQuotaService quotaService;
    private final ModelServiceAuditPort auditClient;
    private final ImageGenTaskSettlementService settlementService;
    private final ImageGenSnapshotService snapshotService;
    private final ImageGenCommandPort imageGenCommandPort;
    private final ImageGenWorkerCatalog workerCatalog;
    private final ImageGenSourceService sourceService;
    private final ImageGenConditionService conditionService;

    public ImageGenTaskController(ImageGenTaskService taskService,
                                  ImageGenQueueStatusService queueStatusService,
                                  ImageGenDispatchService dispatchService,
                                  MinioTemplate minio,
                                  ConsoleQuotaService quotaService,
                                  ModelServiceAuditPort auditClient,
                                  ImageGenTaskSettlementService settlementService,
                                  ImageGenSnapshotService snapshotService,
                                  ImageGenCommandPort imageGenCommandPort,
                                  ImageGenWorkerCatalog workerCatalog,
                                  ImageGenSourceService sourceService,
                                  ImageGenConditionService conditionService) {
        this.taskService = taskService;
        this.queueStatusService = queueStatusService;
        this.dispatchService = dispatchService;
        this.minio = minio;
        this.quotaService = quotaService;
        this.auditClient = auditClient;
        this.settlementService = settlementService;
        this.snapshotService = snapshotService;
        this.imageGenCommandPort = imageGenCommandPort;
        this.workerCatalog = workerCatalog;
        this.sourceService = sourceService;
        this.conditionService = conditionService;
    }

    /**
     * 提交文生图任务。
     *
     * @param idempotencyKey 幂等键（可选；缺省自动生成）
     * @param request        生成请求
     * @return 202 + 任务
     */
    @Operation(summary = "提交文生图任务", description = "202 + taskId；相同 Idempotency-Key 幂等返回")
    @RequirePermission(module = "imagegen", action = "create")
    @PostMapping("/generations")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<ImageGenTaskResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ImageGenerationRequest request) {
        quotaService.checkAndConsume(1);
        ImageGenTask task = taskService.create(new ImageGenTaskCreateCmd(
                idempotencyKey, request.modelId(), request.baseModelId(), request.variantId(),
                request.adapterArtifactId(), request.baseModelUri(),
                request.baseDigest(), request.adapterUri(), request.adapterDigest(),
                request.prompt(), request.negativePrompt(),
                request.width(), request.height(), request.steps(), request.cfg(),
                request.seed(), request.scheduler(), request.priority(),
                Boolean.TRUE.equals(request.snapshotEnabled()), request.snapshotIntervalSteps(),
                request.snapshotMaxCount(), request.sourceUrl(), request.sourceAutoFetch(),
                UserContext.get() == null ? null : UserContext.get().getUserId(),
                UserContext.get() == null ? null : UserContext.get().getUsername()));
        auditClient.record("imagegen.create", "model-service", String.valueOf(task.getId()),
                java.util.Map.of(
                        "taskId", task.getId(),
                        "modelId", request.modelId(),
                        "promptChars", request.prompt() == null ? 0 : request.prompt().length(),
                        "width", request.width() == null ? 0 : request.width(),
                        "height", request.height() == null ? 0 : request.height()));
        return Result.ok(ImageGenTaskResponse.from(task,
                sourceService.find(task.getId()).orElse(null),
                conditionService.find(task.getId()).orElse(null)));
    }

    /**
     * 提交带单图 subject 生成参考图的任务。
     *
     * @param idempotencyKey 幂等键
     * @param request        生成请求
     * @param reference      生成参考图
     * @return 202 + 任务
     */
    @Operation(summary = "提交带生成参考图的文生图任务")
    @RequirePermission(module = "imagegen", action = "create")
    @PostMapping(path = "/generations/with-reference", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<ImageGenTaskResponse> createWithReference(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestPart("request") ImageGenerationRequest request,
            @RequestPart("reference") MultipartFile reference) {
        conditionService.assertSupported(request.modelId());
        quotaService.checkAndConsume(1);
        try {
            ImageGenTask task = taskService.createWithReference(
                    toCmd(idempotencyKey, request), reference.getBytes());
            auditClient.record("imagegen.create_with_reference", "model-service",
                    String.valueOf(task.getId()), java.util.Map.of(
                            "taskId", task.getId(), "modelId", request.modelId(),
                            "referenceBytes", reference.getSize()));
            return Result.ok(ImageGenTaskResponse.from(task,
                    sourceService.find(task.getId()).orElse(null),
                    conditionService.find(task.getId()).orElse(null)));
        } catch (java.io.IOException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "读取生成参考图失败");
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
    }

    /** 创建命令构造，避免 multipart 与 JSON 创建参数漂移。 */
    private ImageGenTaskCreateCmd toCmd(String key, ImageGenerationRequest request) {
        return new ImageGenTaskCreateCmd(
                key, request.modelId(), request.baseModelId(), request.variantId(),
                request.adapterArtifactId(), request.baseModelUri(), request.baseDigest(),
                request.adapterUri(), request.adapterDigest(), request.prompt(),
                request.negativePrompt(), request.width(), request.height(), request.steps(),
                request.cfg(), request.seed(), request.scheduler(), request.priority(),
                Boolean.TRUE.equals(request.snapshotEnabled()), request.snapshotIntervalSteps(),
                request.snapshotMaxCount(), request.sourceUrl(), request.sourceAutoFetch(),
                UserContext.get() == null ? null : UserContext.get().getUserId(),
                UserContext.get() == null ? null : UserContext.get().getUsername());
    }

    /**
     * 分页查询当前租户任务。
     *
     * @param page   页码
     * @param size   每页条数
     * @param status 状态过滤，可空
     * @param scope  生命周期范围：active/recent/all，默认 recent
     * @return 分页任务
     */
    @Operation(summary = "分页查询图像生成任务")
    @GetMapping("/tasks")
    public Result<PageResult<ImageGenTaskResponse>> page(
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "recent") String scope) {
        PageResult<ImageGenTask> result = taskService.page(status, scope, page, size);
        var ids = result.records().stream()
                .map(com.maas.serving.domain.entity.ImageGenTask::getId).toList();
        var sources = sourceService.findMap(ids);
        var conditions = conditionService.findMap(ids);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream()
                        .map(task -> ImageGenTaskResponse.from(task, sources.get(task.getId()),
                                conditions.get(task.getId())))
                        .toList()));
    }

    /** 隐藏终态任务；保留输出与审计，仅从默认列表移除。 */
    @Operation(summary = "隐藏图像生成任务")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/tasks/{id}/hide")
    public Result<ImageGenTaskResponse> hide(@PathVariable Long id) {
        ImageGenTask task = taskService.hide(id);
        auditClient.record("imagegen.hide", "model-service", String.valueOf(id),
                java.util.Map.of("taskId", id));
        return Result.ok(ImageGenTaskResponse.from(task));
    }

    /** 恢复隐藏任务。 */
    @Operation(summary = "恢复隐藏图像生成任务")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/tasks/{id}/unhide")
    public Result<ImageGenTaskResponse> unhide(@PathVariable Long id) {
        ImageGenTask task = taskService.unhide(id);
        auditClient.record("imagegen.unhide", "model-service", String.valueOf(id),
                java.util.Map.of("taskId", id));
        return Result.ok(ImageGenTaskResponse.from(task));
    }

    /** 批量隐藏终态任务。 */
    @Operation(summary = "批量隐藏图像生成任务")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/tasks/batch-hide")
    public Result<ImageGenTaskBatchDeleteResponse> batchHide(
            @Valid @RequestBody ImageGenTaskBatchDeleteRequest request) {
        int hidden = 0;
        java.util.List<Long> skipped = new java.util.ArrayList<>();
        for (Long id : request.ids()) {
            try {
                taskService.hide(id);
                auditClient.record("imagegen.hide", "model-service", String.valueOf(id),
                        java.util.Map.of("taskId", id));
                hidden++;
            } catch (Exception ex) {  // noqa: BLE001 - 部分失败继续
                skipped.add(id);
            }
        }
        return Result.ok(new ImageGenTaskBatchDeleteResponse(hidden, skipped));
    }

    /** 设置收藏/优质结果标记。 */
    @Operation(summary = "收藏图像生成任务")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/tasks/{id}/favorite")
    public Result<ImageGenTaskResponse> favorite(
            @PathVariable Long id, @Valid @RequestBody ImageGenFavoriteRequest request) {
        ImageGenTask task = taskService.setFavorite(id, request.favorite());
        auditClient.record("imagegen.favorite", "model-service", String.valueOf(id),
                java.util.Map.of("taskId", id, "favorite", request.favorite()));
        return Result.ok(ImageGenTaskResponse.from(task));
    }

    /** 失败任务重试；复制完整参数创建新任务。 */
    @Operation(summary = "重试图像生成任务")
    @RequirePermission(module = "imagegen", action = "create")
    @PostMapping("/tasks/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<ImageGenTaskResponse> retry(@PathVariable Long id) {
        quotaService.checkAndConsume(1);
        ImageGenTask task = taskService.retry(id);
        auditClient.record("imagegen.retry", "model-service", String.valueOf(task.getId()),
                java.util.Map.of("taskId", task.getId(), "retryOfTaskId", id));
        return Result.ok(ImageGenTaskResponse.from(task,
                sourceService.find(task.getId()).orElse(null),
                conditionService.find(task.getId()).orElse(null)));
    }

    /**
     * 查询任务。
     *
     * @param id 任务 ID
     * @return 任务
     */
    @Operation(summary = "查询图像生成任务")
    @GetMapping("/tasks/{id}")
    public Result<ImageGenTaskResponse> get(@PathVariable Long id) {
        ImageGenTask task = taskService.get(id);
        return Result.ok(ImageGenTaskResponse.detail(task,
                sourceService.find(id).orElse(null), conditionService.find(id).orElse(null)));
    }

    /**
     * 取消任务。
     *
     * @param id 任务 ID
     * @return 任务（终态幂等）
     */
    @Operation(summary = "取消图像生成任务", description = "queued/leased 立即取消；运行中标记取消意图")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/tasks/{id}/cancel")
    public Result<ImageGenTaskResponse> cancel(@PathVariable Long id) {
        ImageGenTask before = taskService.get(id);
        ImageGenTask task = taskService.cancel(id);
        if (!before.isTerminal()) {
            settlementService.settle(task, "imagegen.cancel");
        }
        dispatchService.cancelIfActive(task);
        return Result.ok(ImageGenTaskResponse.from(task));
    }

    /**
     * 删除失败/已取消任务及快照对象。
     *
     * @param id 任务 ID
     * @return 空结果
     */
    @Operation(summary = "删除图像生成任务", description = "仅失败/已取消任务可删除；同步清理快照对象")
    @RequirePermission(module = "imagegen", action = "delete")
    @DeleteMapping("/tasks/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        ImageGenTask task = taskService.get(id);
        taskService.delete(id);
        auditClient.record("imagegen.delete", "model-service", String.valueOf(id),
                java.util.Map.of("taskId", id, "status", task.getStatus().wire()));
        return Result.ok();
    }

    /**
     * 批量删除失败/已取消任务。
     *
     * @param request 任务 ID 列表
     * @return 删除结果
     */
    @Operation(summary = "批量删除图像生成任务", description = "仅失败/已取消任务可删除")
    @RequirePermission(module = "imagegen", action = "delete")
    @PostMapping("/tasks/batch-delete")
    public Result<ImageGenTaskBatchDeleteResponse> batchDelete(
            @Valid @RequestBody ImageGenTaskBatchDeleteRequest request) {
        int deleted = 0;
        List<Long> skipped = new ArrayList<>();
        for (Long id : request.ids()) {
            try {
                ImageGenTask task = taskService.get(id);
                taskService.delete(id);
                auditClient.record("imagegen.delete", "model-service", String.valueOf(id),
                        java.util.Map.of("taskId", id, "status", task.getStatus().wire()));
                deleted++;
            } catch (Exception ex) {  // noqa: BLE001 - 部分失败继续处理
                skipped.add(id);
            }
        }
        return Result.ok(new ImageGenTaskBatchDeleteResponse(deleted, skipped));
    }

    /**
     * 读取生成参考图（MinIO 代理，前端带 JWT 拉取）。
     *
     * @param id 任务 ID
     * @return 生成参考图流
     */
    @Operation(summary = "读取单图生成参考图")
    @GetMapping("/tasks/{id}/generation-reference")
    public ResponseEntity<StreamingResponseBody> generationReference(@PathVariable Long id) {
        taskService.get(id);
        ImageGenTaskCondition condition = conditionService.find(id)
                .filter(ImageGenTaskCondition::isReady)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "生成参考图不存在"));
        InputStream stream;
        try {
            stream = conditionService.open(condition);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "生成参考图对象不存在");
        }
        return streamImage(stream, condition.getContentType());
    }

    /**
     * 上传来源对照图（JPEG/PNG/WebP，最大 20 MiB）。
     *
     * @param id   任务 ID
     * @param file 图片文件
     * @return 来源状态
     */
    @Operation(summary = "上传图像生成来源对照图")
    @RequirePermission(module = "imagegen", action = "create")
    @PostMapping(path = {"/tasks/{id}/source-comparison", "/tasks/{id}/source-reference"},
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<ImageGenSourceResponse> uploadSourceComparison(
            @PathVariable Long id, @RequestPart("file") MultipartFile file) {
        ImageGenTask task = taskService.get(id);
        try {
            ImageGenTaskSource source = sourceService.upload(id, task.getTenantId(), file.getBytes());
            return Result.ok(ImageGenSourceResponse.from(source));
        } catch (java.io.IOException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "读取来源对照图失败");
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
    }

    /**
     * 读取来源对照图（MinIO 代理，前端带 JWT 拉取）。
     *
     * @param id 任务 ID
     * @return 来源对照图流
     */
    @Operation(summary = "读取图像生成来源对照图")
    @GetMapping({"/tasks/{id}/source-comparison", "/tasks/{id}/source-reference"})
    public ResponseEntity<StreamingResponseBody> sourceComparison(@PathVariable Long id) {
        taskService.get(id);
        ImageGenTaskSource source = sourceService.find(id)
                .filter(ImageGenTaskSource::hasComparisonImage)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "来源对照图尚未就绪"));
        InputStream stream;
        try {
            stream = sourceService.openComparison(source);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "来源对照图对象不存在");
        }
        return streamImage(stream, source.getComparisonContentType());
    }

    /**
     * 读取成功任务图片（MinIO 代理，前端带 JWT 拉取）。
     *
     * @param id 任务 ID
     * @return PNG 流
     */
    @Operation(summary = "读取任务图片")
    @GetMapping("/tasks/{id}/image")
    public ResponseEntity<StreamingResponseBody> image(@PathVariable Long id) {
        ImageGenTask task = taskService.get(id);
        if (task.getStatus() != ImageGenStatus.SUCCEEDED
                || task.getOutputBucket() == null || task.getOutputKey() == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "图像尚未生成");
        }
        InputStream stream;
        try {
            stream = minio.getObject(task.getOutputBucket(), task.getOutputKey());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "图像对象不存在");
        }
        return streamImage(stream);
    }

    /**
     * 查询任务过程快照。
     *
     * @param id 任务 ID
     * @return 快照列表（按步数升序）
     */
    @Operation(summary = "查询图像生成过程快照")
    @GetMapping("/tasks/{id}/snapshots")
    public Result<List<ImageGenSnapshotResponse>> snapshots(@PathVariable Long id) {
        return Result.ok(snapshotService.list(id).stream()
                .map(ImageGenSnapshotResponse::from).toList());
    }

    /**
     * 读取过程快照图片（MinIO 代理）。
     *
     * @param id         任务 ID
     * @param snapshotId 快照 ID
     * @return PNG 流
     */
    @Operation(summary = "读取过程快照图片")
    @GetMapping("/tasks/{id}/snapshots/{snapshotId}/image")
    public ResponseEntity<StreamingResponseBody> snapshotImage(
            @PathVariable Long id, @PathVariable Long snapshotId) {
        ImageGenTaskSnapshot snapshot = snapshotService.get(id, snapshotId);
        InputStream stream;
        try {
            stream = minio.getObject(snapshot.getBucket(), snapshot.getObjectKey());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.NOT_FOUND, "快照对象不存在");
        }
        return streamImage(stream);
    }

    /** MinIO 图片流统一响应。 */
    private ResponseEntity<StreamingResponseBody> streamImage(InputStream stream) {
        return streamImage(stream, "image/png");
    }

    /** MinIO 图片流统一响应；允许来源对照图使用 JPEG/PNG/WebP。 */
    private ResponseEntity<StreamingResponseBody> streamImage(InputStream stream, String contentType) {
        StreamingResponseBody body = output -> {
            try (stream) {
                stream.transferTo(output);
            }
        };
        MediaType mediaType = contentType == null || contentType.isBlank()
                ? MediaType.IMAGE_PNG : MediaType.parseMediaType(contentType);
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=60")
                .body(body);
    }

    /**
     * 查询队列状态。
     *
     * @return 队列快照
     */
    @Operation(summary = "查询图像生成任务队列状态")
    @GetMapping("/queue/status")
    public Result<ImageGenQueueStatusResponse> queueStatus() {
        return Result.ok(queueStatusService.status());
    }

    /**
     * 查询在线图像生成 worker 驻留状态。
     *
     * @return worker 列表
     */
    @Operation(summary = "查询图像生成 worker 驻留状态")
    @GetMapping("/workers")
    public Result<List<ImageGenWorkerView>> workers() {
        return Result.ok(queueStatusService.workers());
    }

    /**
     * 释放指定 imagegen worker 的常驻模型显存。
     *
     * @param nodeId worker 节点 ID
     * @return 空结果
     */
    @Operation(summary = "释放图像生成模型显存", description = "仅在 worker 空闲时卸载模型")
    @RequirePermission(module = "imagegen", action = "update")
    @PostMapping("/workers/{nodeId}/unload")
    public Result<Void> unload(@PathVariable String nodeId) {
        boolean busy = workerCatalog.list(TenantContext.getTenantId()).stream()
                .anyMatch(slot -> nodeId.equals(slot.nodeId()) && slot.busy());
        if (busy) {
            throw new BizException(ErrorCode.IMAGEGEN_WORKER_BUSY);
        }
        if (!imageGenCommandPort.unload(nodeId, "manual")) {
            throw new BizException(ErrorCode.NOT_FOUND, "图像生成 worker 不在线");
        }
        auditClient.record("imagegen.worker.unload", "model-service", nodeId,
                java.util.Map.of("nodeId", nodeId));
        return Result.ok();
    }
}
