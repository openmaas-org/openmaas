/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.eval.adapter.web.dto.EvalTaskCreateRequest;
import com.maas.eval.adapter.web.dto.EvalTaskResponse;
import com.maas.eval.app.dto.EvalTaskCreateCmd;
import com.maas.eval.app.service.EvalTaskService;
import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.vo.EvalStatus;
import com.maas.eval.domain.vo.EvalType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 评测任务接口。 */
@Tag(name = "评测任务", description = "创建/查询评测任务（调用推理 endpoint 打分与门禁）")
@RestController
@RequestMapping("/api/v1/eval-tasks")
public class EvalTaskController {

    private static final Logger log = LoggerFactory.getLogger(EvalTaskController.class);

    private final EvalTaskService service;

    public EvalTaskController(EvalTaskService service) {
        this.service = service;
    }

    /** 创建评测任务（异步执行）。 */
    @Operation(summary = "创建评测任务", description = "创建后异步调用推理 endpoint 对金标集打分，返回 pending")
    @PostMapping
    public Result<EvalTaskResponse> create(@Valid @RequestBody EvalTaskCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/eval-tasks name={} artifactId={} inferenceInstanceId={} evalSetId={}",
                request.name(), request.artifactId(), request.inferenceInstanceId(), request.evalSetId());
        EvalTask task = service.create(new EvalTaskCreateCmd(request.name(), request.artifactId(),
                request.inferenceInstanceId(), request.evalSetId(), parseType(request.evalType()),
                request.method(), request.threshold()));
        log.debug("[REST EXIT] POST /api/v1/eval-tasks status=200 evalTaskId={} status={}",
                task.getId(), task.getStatus());
        return Result.ok(EvalWebAssembler.toTaskResponse(task, tenantId()));
    }

    /** 分页查询。 */
    @Operation(summary = "分页查询评测任务", description = "支持名称关键字与状态")
    @GetMapping
    public Result<PageResult<EvalTaskResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<EvalTask> result = service.page(keyword, parseStatus(status), page, size);
        List<EvalTaskResponse> records = result.records().stream()
                .map(task -> EvalWebAssembler.toTaskResponse(task, tenantId())).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /** 详情（含分数与门禁）。 */
    @Operation(summary = "查询评测任务详情", description = "含 score/gate_passed/metrics")
    @GetMapping("/{id}")
    public Result<EvalTaskResponse> detail(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(EvalWebAssembler.toTaskResponse(service.detail(id), tenantId()));
    }

    private long tenantId() {
        return TenantContext.getTenantId();
    }

    private EvalType parseType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return EvalType.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法评测类型: " + value);
        }
    }

    private EvalStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return EvalStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }
}
