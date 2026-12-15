/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.web.dto.CancelPullRequest;
import com.maas.basemodel.adapter.web.dto.ModelPullRequest;
import com.maas.basemodel.adapter.web.dto.ModelPullTaskResponse;
import com.maas.basemodel.adapter.web.dto.PullTaskQueryRequest;
import com.maas.basemodel.adapter.web.dto.PullEstimateResponse;
import com.maas.basemodel.app.dto.ModelPullCmd;
import com.maas.basemodel.app.dto.PullTaskPageQuery;
import com.maas.basemodel.app.service.ModelPullAppService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.basemodel.infrastructure.rpc.HfEstimateClient;
import com.maas.basemodel.infrastructure.rpc.MsEstimateClient;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 基模拉取接口。
 *
 * <p>分层：adapter/web。触发后创建 pending 任务，有在线 puller 时经 WS 下发 TASK_ASSIGN；
 * 无在线 puller 时保持 pending，等待 NODE_REGISTER 重派。</p>
 */
@Tag(name = "基模拉取", description = "触发拉取、查询进度、取消")
@RestController
@RequestMapping("/api/v1")
public class ModelPullController {

    private static final Logger log = LoggerFactory.getLogger(ModelPullController.class);

    private final ModelPullAppService pullAppService;
    private final HfEstimateClient hfEstimateClient;
    private final MsEstimateClient msEstimateClient;
    private final com.maas.basemodel.app.support.ModelPullEventQueryService eventQueryService;

    public ModelPullController(ModelPullAppService pullAppService,
                               HfEstimateClient hfEstimateClient,
                               MsEstimateClient msEstimateClient,
                               com.maas.basemodel.app.support.ModelPullEventQueryService eventQueryService) {
        this.pullAppService = pullAppService;
        this.hfEstimateClient = hfEstimateClient;
        this.msEstimateClient = msEstimateClient;
        this.eventQueryService = eventQueryService;
    }

    /**
     * 拉取前体积估算（按来源代理 HF / ModelScope API）。
     *
     * @param source   来源 hf/modelscope，默认 hf
     * @param repoId   仓库 ID
     * @param revision 版本，可空
     * @return 估算结果
     */
    @Operation(summary = "拉取体积估算", description = "按来源读取仓库文件大小，用于拉取前提示与存在性校验")
    @GetMapping("/pull-estimates")
    public Result<PullEstimateResponse> estimate(
            @RequestParam(defaultValue = "hf") String source,
            @RequestParam String repoId,
            @RequestParam(required = false) String revision) {
        boolean ms = "modelscope".equalsIgnoreCase(source);
        HfEstimateClient.Estimate estimate = ms
                ? msEstimateClient.estimate(repoId, revision)
                : hfEstimateClient.estimate(repoId, revision);
        List<PullEstimateResponse.FileSize> files = estimate.largeFiles().stream()
                .map(f -> new PullEstimateResponse.FileSize(f.path(), f.size()))
                .toList();
        String note = estimate.known() ? null
                : ("模型仓库不存在或来源不可达（" + (ms ? "modelscope" : "huggingface") + "）");
        return Result.ok(new PullEstimateResponse(ms ? "modelscope" : "hf", estimate.repoId(),
                estimate.revision(), estimate.known(), note, estimate.fileCount(),
                estimate.totalBytes(), files));
    }

    /**
     * 触发基模拉取（202 Accepted）。
     *
     * @param id      基模 ID
     * @param request 可选请求，缺省字段回落基模注册值
     * @return 新建任务（status=pending）
     */
    @Operation(summary = "触发基模拉取", description = "创建任务并下发；立即返回 taskId，进度另查")
    @PostMapping("/base-models/{id}/pull")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<ModelPullTaskResponse> trigger(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) ModelPullRequest request) {
        long begin = System.currentTimeMillis();
        log.debug("[REST ENTRY] POST /api/v1/base-models/{}/pull body={}", id, request);
        ModelPullTask task = pullAppService.trigger(id, toCmd(request));
        log.debug("[REST EXIT] POST /api/v1/base-models/{}/pull status=202 durationMs={} taskId={}",
                id, System.currentTimeMillis() - begin, task.getId());
        return Result.ok(BaseModelWebAssembler.toTaskResponse(task));
    }

    /**
     * 分页查询全部拉取任务（全局）。
     *
     * @param request 分页条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询拉取任务", description = "全局任务列表，支持状态筛选，按创建时间倒序")
    @GetMapping("/model-pull-tasks")
    public Result<PageResult<ModelPullTaskResponse>> pageAll(@Valid PullTaskQueryRequest request) {
        long begin = System.currentTimeMillis();
        log.debug("[REST ENTRY] GET /api/v1/model-pull-tasks page={} size={} status={}",
                request.page(), request.size(), request.status());
        PullTaskPageQuery query = new PullTaskPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()), parseStatus(request.status()),
                request.keyword(), request.source());
        PageResult<ModelPullTask> page = pullAppService.pageAll(query);
        java.util.Map<Long, String> names = pullAppService.modelNames(
                page.records().stream().map(ModelPullTask::getBaseModelId).toList());
        List<ModelPullTaskResponse> records = page.records().stream()
                .map(task -> BaseModelWebAssembler.toTaskResponse(task, names.get(task.getBaseModelId())))
                .toList();
        log.debug("[REST EXIT] GET /api/v1/model-pull-tasks status=200 durationMs={} total={}",
                System.currentTimeMillis() - begin, page.total());
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询某基模的拉取记录。
     *
     * @param id      基模 ID
     * @param request 分页条件
     * @return 分页结果
     */
    @Operation(summary = "查询基模拉取记录", description = "分页返回该基模历史拉取任务，按创建时间倒序")
    @GetMapping("/base-models/{id}/pulls")
    public Result<PageResult<ModelPullTaskResponse>> listByModel(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Valid PullTaskQueryRequest request) {
        PullTaskPageQuery query = new PullTaskPageQuery(
                pageOrDefault(request.page()), sizeOrDefault(request.size()), parseStatus(request.status()),
                null, null);
        PageResult<ModelPullTask> page = pullAppService.pageByModel(id, query);
        java.util.Map<Long, String> names = pullAppService.modelNames(
                page.records().stream().map(ModelPullTask::getBaseModelId).toList());
        List<ModelPullTaskResponse> records = page.records().stream()
                .map(task -> BaseModelWebAssembler.toTaskResponse(task, names.get(task.getBaseModelId())))
                .toList();
        return Result.ok(PageResult.of(page.page(), page.size(), page.total(), records));
    }

    /**
     * 查询拉取任务进度（轮询入口）。
     *
     * @param taskId 任务 ID
     * @return 任务详情
     */
    @Operation(summary = "查询拉取任务进度", description = "按 taskId 查询状态、进度百分比、字节/文件计数")
    @GetMapping("/model-pull-tasks/{taskId}")
    public Result<ModelPullTaskResponse> task(
            @Parameter(description = "拉取任务 ID") @PathVariable Long taskId) {
        log.debug("[REST ENTRY] GET /api/v1/model-pull-tasks/{}", taskId);
        return Result.ok(BaseModelWebAssembler.toTaskResponse(pullAppService.taskDetail(taskId)));
    }

    /**
     * 取消拉取任务。
     *
     * @param taskId  任务 ID
     * @param request 取消请求，可空
     * @return 更新后的任务
     */
    /** 拉取任务事件（时间线）。 */
    @Operation(summary = "拉取任务事件", description = "按任务返回事件审计（升序）")
    @GetMapping("/model-pull-tasks/{taskId}/events")
    public Result<java.util.List<java.util.Map<String, Object>>> events(
            @Parameter(description = "任务 ID") @PathVariable Long taskId) {
        return Result.ok(eventQueryService.list(taskId));
    }

    @Operation(summary = "取消拉取任务", description = "下发 TASK_CANCEL，puller 回执后置 cancelled")
    @PostMapping("/model-pull-tasks/{taskId}/cancel")
    public Result<ModelPullTaskResponse> cancel(
            @Parameter(description = "拉取任务 ID") @PathVariable Long taskId,
            @RequestBody(required = false) CancelPullRequest request) {
        String reason = request == null ? null : request.reason();
        log.debug("[REST ENTRY] POST /api/v1/model-pull-tasks/{}/cancel reason={}", taskId, reason);
        return Result.ok(BaseModelWebAssembler.toTaskResponse(pullAppService.cancel(taskId, reason)));
    }

    @Operation(summary = "删除拉取任务", description = "进行中先取消；随后逻辑删除记录")
    @DeleteMapping("/model-pull-tasks/{taskId}")
    public Result<Void> delete(@PathVariable Long taskId) {
        log.debug("[REST ENTRY] DELETE /api/v1/model-pull-tasks/{}", taskId);
        pullAppService.delete(taskId);
        return Result.ok();
    }

    @Operation(summary = "暂停拉取任务", description = "置 paused 并停止传输；保留断点，可用 resume 续传")
    @PostMapping("/model-pull-tasks/{taskId}/pause")
    public Result<ModelPullTaskResponse> pause(@PathVariable Long taskId) {
        log.debug("[REST ENTRY] POST /api/v1/model-pull-tasks/{}/pause", taskId);
        return Result.ok(BaseModelWebAssembler.toTaskResponse(pullAppService.pause(taskId)));
    }

    @Operation(summary = "恢复拉取任务", description = "paused → pending 重新下发，staging 续传")
    @PostMapping("/model-pull-tasks/{taskId}/resume")
    public Result<ModelPullTaskResponse> resume(@PathVariable Long taskId) {
        log.debug("[REST ENTRY] POST /api/v1/model-pull-tasks/{}/resume", taskId);
        return Result.ok(BaseModelWebAssembler.toTaskResponse(pullAppService.resume(taskId)));
    }

    @Operation(summary = "重试拉取任务", description = "仅失败/取消任务可重试；复用同任务并利用 staging 续传")
    @PostMapping("/model-pull-tasks/{taskId}/retry")
    public Result<ModelPullTaskResponse> retry(
            @Parameter(description = "拉取任务 ID") @PathVariable Long taskId) {
        log.debug("[REST ENTRY] POST /api/v1/model-pull-tasks/{}/retry", taskId);
        return Result.ok(BaseModelWebAssembler.toTaskResponse(pullAppService.retry(taskId)));
    }

    /** 请求 → 拉取命令（请求为空时全部回落注册值）。 */
    private ModelPullCmd toCmd(ModelPullRequest request) {
        if (request == null) {
            return new ModelPullCmd(null, null, null, null, null, null, null, null, null);
        }
        return new ModelPullCmd(request.source(), request.repoId(), request.revision(),
                request.files(), request.excludePatterns(), request.endpoint(),
                request.secretRef(), request.timeoutSeconds(), request.pullerNodeId());
    }

    /** 页码默认 1。 */
    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    /** 每页默认 20。 */
    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    /** 解析任务状态；非法返回 40000。 */
    private PullStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return PullStatus.fromWire(status);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法任务状态: " + status);
        }
    }
}
