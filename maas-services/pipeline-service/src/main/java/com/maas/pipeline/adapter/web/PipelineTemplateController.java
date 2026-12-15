/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.adapter.web.dto.PipelineTemplateRequest;
import com.maas.pipeline.adapter.web.dto.PipelineTemplateResponse;
import com.maas.pipeline.app.service.PipelineTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 流水线用户模板接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "AI 训推流水线-模板", description = "私有/租户共享模板")
@RestController
@RequestMapping("/api/v1/pipeline/templates")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineTemplateController {

    private final PipelineTemplateService service;

    public PipelineTemplateController(PipelineTemplateService service) {
        this.service = service;
    }

    /** 创建模板。 */
    @Operation(summary = "创建流水线模板")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping
    public Result<PipelineTemplateResponse> create(@Valid @RequestBody PipelineTemplateRequest request) {
        return Result.ok(service.create(request));
    }

    /** 查询可见模板。 */
    @Operation(summary = "查询流水线模板")
    @GetMapping
    public Result<List<PipelineTemplateResponse>> list(@RequestParam(required = false) String keyword,
                                                       @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(service.list(keyword, limit));
    }

    /** 模板详情。 */
    @Operation(summary = "查询流水线模板详情")
    @GetMapping("/{id}")
    public Result<PipelineTemplateResponse> detail(@PathVariable Long id) {
        return Result.ok(service.detail(id));
    }

    /** 更新模板。 */
    @Operation(summary = "更新流水线模板")
    @RequirePermission(module = "pipeline", action = "update")
    @PutMapping("/{id}")
    public Result<PipelineTemplateResponse> update(@PathVariable Long id,
                                                   @Valid @RequestBody PipelineTemplateRequest request) {
        return Result.ok(service.update(id, request));
    }

    /** 删除模板。 */
    @Operation(summary = "删除流水线模板")
    @RequirePermission(module = "pipeline", action = "create")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null);
    }
}
