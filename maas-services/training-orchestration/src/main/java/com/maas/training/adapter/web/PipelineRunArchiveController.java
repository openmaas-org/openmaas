/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.training.app.service.PipelineRunArchiveService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 流水线运行归档接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "流水线归档", description = "运行记录持久化与审计")
@RestController
@RequestMapping("/api/v1/pipeline-runs/archive")
@RequirePermission(module = "training", action = "read")
public class PipelineRunArchiveController {

    private final PipelineRunArchiveService service;

    public PipelineRunArchiveController(PipelineRunArchiveService service) {
        this.service = service;
    }

    /** 幂等归档。 */
    @Operation(summary = "归档流水线运行")
    @PostMapping
    public Result<Map<String, Object>> archive(@RequestBody Map<String, Object> payload) {
        return Result.ok(service.archive(payload));
    }

    /** 最近归档。 */
    @Operation(summary = "查询流水线归档")
    @GetMapping
    public Result<List<Map<String, Object>>> list(@RequestParam(defaultValue = "30") int limit) {
        return Result.ok(service.list(limit));
    }

    /** 归档详情。 */
    @Operation(summary = "查询流水线归档详情")
    @GetMapping("/{runId}")
    public Result<Map<String, Object>> detail(@PathVariable String runId) {
        return Result.ok(service.detail(runId));
    }
}
