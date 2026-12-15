/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanCloneRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanCompareRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanCompareResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanDetailResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanListItemResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanQueryRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanPreflightResponse;
import com.maas.compress.app.service.CompressionPlanCompareService;
import com.maas.compress.app.service.CompressionPlanExecutor;
import com.maas.compress.app.service.CompressionPlanPreflightService;
import com.maas.compress.app.service.CompressionPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 压缩方案只读接口。 */
@Tag(name = "压缩方案", description = "单节点 plan 与执行计划只读预览")
@RestController
@RequestMapping("/api/v1/compression-plans")
public class CompressionPlanController {

    private final CompressionPlanService planService;
    private final CompressionPlanExecutor planExecutor;
    private final CompressionPlanPreflightService preflightService;
    private final CompressionPlanCompareService compareService;
    private final ObjectMapper objectMapper;

    public CompressionPlanController(CompressionPlanService planService,
                                     CompressionPlanExecutor planExecutor,
                                     CompressionPlanPreflightService preflightService,
                                     CompressionPlanCompareService compareService,
                                     ObjectMapper objectMapper) {
        this.planService = planService;
        this.planExecutor = planExecutor;
        this.preflightService = preflightService;
        this.compareService = compareService;
        this.objectMapper = objectMapper;
    }

    /** 创建线性 Plan。 */
    @Operation(summary = "创建线性压缩方案")
    @PostMapping
    public Result<CompressionPlanDetailResponse> create(
            @jakarta.validation.Valid @RequestBody CompressionPlanCreateRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.createPlan(request, idempotencyKey), objectMapper));
    }

    /** 方案列表。 */
    @Operation(summary = "分页查询压缩方案")
    @GetMapping
    public Result<PageResult<CompressionPlanListItemResponse>> page(
            @jakarta.validation.Valid CompressionPlanQueryRequest request) {
        long page = request.page() == null || request.page() < 1 ? 1 : request.page();
        long size = request.size() == null || request.size() < 1 ? 20 : Math.min(100, request.size());
        PageResult<com.maas.compress.domain.entity.CompressionPlanListItem> result =
                planService.list(request.keyword(), request.status(), request.method(),
                        request.createdFrom(), request.createdTo(), request.scope(), request.sort(),
                        page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(row -> new CompressionPlanListItemResponse(
                        row.id(), row.name(), row.status(), row.templateId(), row.sourceModelId(),
                        row.sourceArtifactId(), row.sourceName(), row.createdBy(),
                        row.createdByName(), row.archivedAt(), row.archivedBy(),
                        row.createdAt(), row.updatedAt())).toList()));
    }

    /** 保存前校验画布定义，不落库。 */
    @Operation(summary = "预检压缩方案定义")
    @PostMapping("/preflight")
    public Result<CompressionPlanPreflightResponse> preflight(
            @jakarta.validation.Valid @RequestBody CompressionPlanCreateRequest request) {
        return Result.ok(preflightService.preflight(request));
    }

    /** 对比 2-5 个方案。 */
    @Operation(summary = "对比压缩方案")
    @PostMapping("/compare")
    public Result<CompressionPlanCompareResponse> compare(
            @jakarta.validation.Valid @RequestBody CompressionPlanCompareRequest request) {
        return Result.ok(compareService.compare(request));
    }

    /** 查询方案详情。 */
    @Operation(summary = "查询压缩方案详情")
    @GetMapping("/{id}")
    public Result<CompressionPlanDetailResponse> detail(@PathVariable Long id) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.detail(TenantContext.getTenantId(), id), objectMapper));
    }

    /** 校验方案。 */
    @Operation(summary = "校验压缩方案")
    @PostMapping("/{id}/validate")
    public Result<CompressionPlanDetailResponse> validate(@PathVariable Long id) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(planService.validatePlan(id),
                objectMapper));
    }

    /** 运行方案。 */
    @Operation(summary = "运行压缩方案")
    @PostMapping("/{id}/run")
    public Result<CompressionPlanDetailResponse> run(@PathVariable Long id) {
        planExecutor.start(id);
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.detail(TenantContext.getTenantId(), id), objectMapper));
    }

    /** 取消方案当前运行。 */
    @Operation(summary = "取消压缩方案运行")
    @PostMapping("/{id}/cancel")
    public Result<CompressionPlanDetailResponse> cancel(@PathVariable Long id) {
        planExecutor.cancel(id);
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.detail(TenantContext.getTenantId(), id), objectMapper));
    }

    /** 手动重试失败步骤。 */
    @Operation(summary = "重试失败步骤")
    @PostMapping("/{id}/steps/{stepRunId}/retry")
    public Result<CompressionPlanDetailResponse> retryStep(@PathVariable Long id,
                                                            @PathVariable Long stepRunId) {
        planExecutor.retryStep(id, stepRunId);
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.detail(TenantContext.getTenantId(), id), objectMapper));
    }

    /** 复制方案为新草稿。 */
    @Operation(summary = "复制压缩方案")
    @PostMapping("/{id}/clone")
    public Result<CompressionPlanDetailResponse> clone(
            @PathVariable Long id,
            @jakarta.validation.Valid @RequestBody(required = false) CompressionPlanCloneRequest request) {
        CompressionPlanCloneRequest safe = request == null
                ? new CompressionPlanCloneRequest(null, null, null, null) : request;
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.clonePlan(id, safe), objectMapper));
    }

    /** 更新草稿方案。 */
    @Operation(summary = "更新草稿压缩方案")
    @PutMapping("/{id}")
    public Result<CompressionPlanDetailResponse> update(
            @PathVariable Long id,
            @jakarta.validation.Valid @RequestBody CompressionPlanCreateRequest request) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.updateDraft(id, request), objectMapper));
    }

    /** 归档方案（只影响默认列表可见性）。 */
    @Operation(summary = "归档压缩方案")
    @PostMapping("/{id}/archive")
    public Result<Void> archive(@PathVariable Long id) {
        planService.archive(id);
        return Result.ok();
    }

    /** 取消归档。 */
    @Operation(summary = "取消归档压缩方案")
    @PostMapping("/{id}/unarchive")
    public Result<Void> unarchive(@PathVariable Long id) {
        planService.unarchive(id);
        return Result.ok();
    }

    /** 删除草稿方案。 */
    @Operation(summary = "删除草稿压缩方案")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        planService.deleteDraft(id);
        return Result.ok();
    }

    /** 按压缩任务查询执行计划。 */
    @Operation(summary = "按任务查询执行计划")
    @GetMapping("/by-job/{jobId}")
    public Result<CompressionPlanDetailResponse> byJob(@PathVariable Long jobId) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                planService.detailByJob(TenantContext.getTenantId(), jobId), objectMapper));
    }
}
