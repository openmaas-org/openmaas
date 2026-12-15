/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.adapter.web.dto.PipelineRunCreateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunQueryRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunResponse;
import com.maas.pipeline.adapter.web.dto.PipelinePreflightResponse;
import com.maas.pipeline.adapter.web.dto.PipelineRunStartRequest;
import com.maas.pipeline.adapter.web.dto.PipelineRunUpdateRequest;
import com.maas.pipeline.app.service.PipelinePreflightService;
import com.maas.pipeline.app.service.PipelineRunService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 流水线运行接口。
 *
 * <p>分层：adapter/web。仅做协议转换；状态与资源校验在 app/domain。</p>
 */
@Tag(name = "AI 训推流水线", description = "运行创建、查询、启动、取消与重试")
@RestController
@RequestMapping("/api/v1/pipeline/runs")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineRunController {

    private final PipelineRunService service;
    private final PipelinePreflightService preflightService;

    public PipelineRunController(PipelineRunService service,
                                 PipelinePreflightService preflightService) {
        this.service = service;
        this.preflightService = preflightService;
    }

    /** 创建草稿运行。 */
    @Operation(summary = "创建流水线运行")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping
    public Result<PipelineRunResponse> create(@Valid @RequestBody PipelineRunCreateRequest request) {
        return Result.ok(service.create(request));
    }

    /** 分页查询。 */
    @Operation(summary = "分页查询流水线运行")
    @GetMapping
    public Result<PageResult<PipelineRunResponse>> page(@Valid PipelineRunQueryRequest request) {
        return Result.ok(service.page(request));
    }

    /** 最近成功运行基线。 */
    @Operation(summary = "查询流水线运行基线")
    @GetMapping("/baseline")
    public Result<Map<String, Object>> baseline(@RequestParam(defaultValue = "20") int limit) {
        return Result.ok(service.baseline(limit));
    }

    /** 查询详情。 */
    @Operation(summary = "查询流水线运行详情")
    @GetMapping("/{runId}")
    public Result<PipelineRunResponse> detail(@PathVariable String runId) {
        return Result.ok(service.detail(runId));
    }

    /** 更新草稿名称。 */
    @Operation(summary = "更新流水线运行")
    @RequirePermission(module = "pipeline", action = "update")
    @PatchMapping("/{runId}")
    public Result<PipelineRunResponse> update(@PathVariable String runId,
                                              @Valid @RequestBody PipelineRunUpdateRequest request) {
        return Result.ok(service.update(runId, request));
    }

    /** 执行预检并保存快照。 */
    @Operation(summary = "预检流水线运行")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping("/{runId}/preflight")
    public Result<PipelinePreflightResponse> preflight(@PathVariable String runId) {
        return Result.ok(preflightService.check(runId));
    }

    /** 启动运行。 */
    @Operation(summary = "启动流水线运行")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping("/{runId}/start")
    public Result<PipelineRunResponse> start(@PathVariable String runId,
                                             @Valid @RequestBody PipelineRunStartRequest request) {
        return Result.ok(service.start(runId, request));
    }

    /** 审批通过。 */
    @Operation(summary = "审批通过流水线运行")
    @RequirePermission(module = "pipeline", action = "update")
    @PostMapping("/{runId}/approve")
    public Result<PipelineRunResponse> approve(@PathVariable String runId,
                                               @RequestBody(required = false) Map<String, String> body) {
        return Result.ok(service.approve(runId, body == null ? null : body.get("note")));
    }

    /** 审批驳回。 */
    @Operation(summary = "审批驳回流水线运行")
    @RequirePermission(module = "pipeline", action = "update")
    @PostMapping("/{runId}/reject")
    public Result<PipelineRunResponse> reject(@PathVariable String runId,
                                              @RequestBody(required = false) Map<String, String> body) {
        return Result.ok(service.reject(runId, body == null ? null : body.get("note")));
    }

    /** 取消运行。 */
    @Operation(summary = "取消流水线运行")
    @RequirePermission(module = "pipeline", action = "cancel")
    @PostMapping("/{runId}/cancel")
    public Result<PipelineRunResponse> cancel(@PathVariable String runId) {
        return Result.ok(service.cancel(runId));
    }

    /** 从失败阶段重试。 */
    @Operation(summary = "重试流水线运行")
    @RequirePermission(module = "pipeline", action = "retry")
    @PostMapping("/{runId}/retry")
    public Result<PipelineRunResponse> retry(@PathVariable String runId) {
        return Result.ok(service.retry(runId));
    }

    /** 复制为新运行。 */
    @Operation(summary = "重新运行流水线")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping("/{runId}/rerun")
    public Result<PipelineRunResponse> rerun(@PathVariable String runId) {
        return Result.ok(service.rerun(runId));
    }
}
