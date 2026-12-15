/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.dataset.adapter.web.dto.DatasetImportRequest;
import com.maas.dataset.adapter.web.dto.DatasetImportTaskResponse;
import com.maas.dataset.app.dto.ImportTaskPageQuery;
import com.maas.dataset.app.service.DatasetImportAppService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.vo.ImportStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 数据集导入接口。
 *
 * <p>分层：adapter/web。触发后创建 pending 任务，有在线 dataset-importer 时下发 TASK_ASSIGN。</p>
 */
@Tag(name = "数据集导入", description = "触发导入、查询任务、取消")
@RestController
@RequestMapping("/api/v1")
@RequirePermission(module = "dataset", action = "read")
public class DatasetImportController {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportController.class);

    private final DatasetImportAppService importService;

    public DatasetImportController(DatasetImportAppService importService) {
        this.importService = importService;
    }

    /** 触发数据集导入（202）。 */
    @Operation(summary = "触发数据集导入", description = "创建任务并下发；立即返回 taskId，进度另查")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/datasets/{id}/import")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<DatasetImportTaskResponse> trigger(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @Valid @RequestBody(required = false) DatasetImportRequest request) {
        String source = request == null ? null : request.source();
        String repoId = request == null ? null : request.repoId();
        String revision = request == null ? null : request.revision();
        List<String> files = request == null ? null : request.files();
        log.debug("[REST ENTRY] POST /api/v1/datasets/{}/import source={} repoId={}", id, source, repoId);
        DatasetImportTask task = importService.trigger(id, source, repoId, revision, files);
        return Result.ok(DatasetImportWebAssembler.toResponse(task));
    }

    /** 某数据集的导入任务分页。 */
    @Operation(summary = "查询数据集导入任务", description = "分页返回该数据集导入历史")
    @GetMapping("/datasets/{id}/imports")
    public Result<PageResult<DatasetImportTaskResponse>> listByDataset(
            @Parameter(description = "数据集 ID") @PathVariable Long id,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String status) {
        ImportTaskPageQuery query = new ImportTaskPageQuery(
                page == null ? 1L : page, size == null ? 20L : size, parseStatus(status));
        PageResult<DatasetImportTask> result = importService.pageByDataset(id, query);
        List<DatasetImportTaskResponse> records = result.records().stream()
                .map(DatasetImportWebAssembler::toResponse).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /** 导入任务详情。 */
    @Operation(summary = "查询导入任务详情", description = "按 taskId 查询状态/进度")
    @GetMapping("/dataset-imports/{taskId}")
    public Result<DatasetImportTaskResponse> detail(
            @Parameter(description = "导入任务 ID") @PathVariable Long taskId) {
        return Result.ok(DatasetImportWebAssembler.toResponse(importService.taskDetail(taskId)));
    }

    /** 取消导入任务。 */
    @Operation(summary = "取消导入任务", description = "下发 TASK_CANCEL 并置 cancelled")
    @RequirePermission(module = "dataset", action = "delete")
    @PostMapping("/dataset-imports/{taskId}/cancel")
    public Result<DatasetImportTaskResponse> cancel(
            @Parameter(description = "导入任务 ID") @PathVariable Long taskId,
            @RequestBody(required = false) java.util.Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        return Result.ok(DatasetImportWebAssembler.toResponse(importService.cancel(taskId, reason)));
    }

    /** 暂停导入任务（保留断点，可恢复续传）。 */
    @Operation(summary = "暂停导入任务", description = "置 paused 并下发停止；保留断点，可 resume 续传")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/dataset-imports/{taskId}/pause")
    public Result<DatasetImportTaskResponse> pause(
            @Parameter(description = "导入任务 ID") @PathVariable Long taskId) {
        log.debug("[REST ENTRY] POST /api/v1/dataset-imports/{}/pause", taskId);
        return Result.ok(DatasetImportWebAssembler.toResponse(importService.pause(taskId)));
    }

    /** 手动重试失败导入（FAILED → PENDING，保留断点）。 */
    @Operation(summary = "重试导入任务", description = "仅 failed：FAILED → PENDING 并重新下发")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/dataset-imports/{taskId}/retry")
    public Result<DatasetImportTaskResponse> retry(
            @Parameter(description = "导入任务 ID") @PathVariable Long taskId) {
        return Result.ok(DatasetImportWebAssembler.toResponse(importService.retryFailed(taskId)));
    }

    /** 恢复导入任务（paused → pending 续传）。 */
    @Operation(summary = "恢复导入任务", description = "paused → pending 重新下发，断点续传")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/dataset-imports/{taskId}/resume")
    public Result<DatasetImportTaskResponse> resume(
            @Parameter(description = "导入任务 ID") @PathVariable Long taskId) {
        log.debug("[REST ENTRY] POST /api/v1/dataset-imports/{}/resume", taskId);
        return Result.ok(DatasetImportWebAssembler.toResponse(importService.resume(taskId)));
    }

    private ImportStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ImportStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法任务状态: " + value);
        }
    }
}
