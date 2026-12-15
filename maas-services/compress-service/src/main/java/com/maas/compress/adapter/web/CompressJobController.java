/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.CompressJobCreateRequest;
import com.maas.compress.adapter.web.dto.CompressJobQueryRequest;
import com.maas.compress.adapter.web.dto.CompressJobResponse;
import com.maas.compress.app.dto.CompressJobCreateCmd;
import com.maas.compress.app.dto.CompressJobPageQuery;
import com.maas.compress.app.service.CompressJobCommandService;
import com.maas.compress.app.service.CompressJobQueryService;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 压缩任务接口。
 *
 * <p>分层：adapter/web。仅做参数校验与协议转换；创建时在 app 层跨服务校验源引用。</p>
 */
@Tag(name = "模型压缩", description = "压缩任务的创建、查询、取消")
@RestController
@RequestMapping("/api/v1/compress-jobs")
public class CompressJobController {

    private static final Logger log = LoggerFactory.getLogger(CompressJobController.class);

    private final CompressJobCommandService commandService;
    private final CompressJobQueryService queryService;

    public CompressJobController(CompressJobCommandService commandService,
                                 CompressJobQueryService queryService) {
        this.commandService = commandService;
        this.queryService = queryService;
    }

    /**
     * 创建压缩任务。
     *
     * @param request 创建请求
     * @return 新建任务（status=pending）
     */
    @Operation(summary = "创建压缩任务", description = "校验源制品/基模后创建，初始 pending，由 model-compressor 执行")
    @PostMapping
    public Result<CompressJobResponse> create(@Valid @RequestBody CompressJobCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/compress-jobs name={} sourceModelId={} sourceArtifactId={} method={}",
                request.name(), request.sourceModelId(), request.sourceArtifactId(), request.method());
        CompressionJob job = commandService.create(new CompressJobCreateCmd(
                request.name(), request.sourceModelId(), request.sourceArtifactId(),
                parseMethod(request.method()), parseQuant(request.targetQuant()),
                request.calibrationDatasetId(), request.config(), request.resourceSpec(),
                Boolean.TRUE.equals(request.failFast())));
        log.debug("[REST EXIT] POST /api/v1/compress-jobs status=200 jobId={} status={}",
                job.getId(), job.getStatus());
        return Result.ok(CompressWebAssembler.toResponse(job, tenantId()));
    }

    /**
     * 分页查询压缩任务。
     *
     * @param request 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询压缩任务", description = "支持关键字、方法、状态筛选")
    @GetMapping
    public Result<PageResult<CompressJobResponse>> page(@Valid CompressJobQueryRequest request) {
        CompressJobPageQuery query = new CompressJobPageQuery(pageOrDefault(request.page()),
                sizeOrDefault(request.size()), request.keyword(), parseMethod(request.method()),
                parseStatus(request.status()), request.createdFrom(), request.createdTo());
        PageResult<CompressionJob> result = queryService.page(query);
        List<CompressJobResponse> records = result.records().stream()
                .map(job -> CompressWebAssembler.toResponse(job, tenantId())).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /**
     * 查询压缩任务详情。
     *
     * @param id 任务 ID
     * @return 任务详情
     */
    @Operation(summary = "查询压缩任务详情", description = "含进度与产物 ID")
    @GetMapping("/{id}")
    public Result<CompressJobResponse> detail(@Parameter(description = "任务 ID") @PathVariable Long id) {
        return Result.ok(CompressWebAssembler.toResponse(queryService.detail(id), tenantId()));
    }

    /**
     * 取消压缩任务。
     *
     * @param id 任务 ID
     * @return 更新后的任务
     */
    @Operation(summary = "取消压缩任务", description = "非终态任务置 cancelled")
    @PostMapping("/{id}/cancel")
    public Result<CompressJobResponse> cancel(@Parameter(description = "任务 ID") @PathVariable Long id) {
        log.debug("[REST ENTRY] POST /api/v1/compress-jobs/{}/cancel", id);
        return Result.ok(CompressWebAssembler.toResponse(commandService.cancel(id), tenantId()));
    }

    private long tenantId() {
        return TenantContext.getTenantId();
    }

    private long pageOrDefault(Integer page) {
        return page == null ? 1L : page;
    }

    private long sizeOrDefault(Integer size) {
        return size == null ? 20L : size;
    }

    private CompressMethod parseMethod(String value) {
        if (value == null || value.isBlank()) {
            return CompressMethod.AWQ;
        }
        try {
            return CompressMethod.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法压缩方法: " + value);
        }
    }

    private TargetQuant parseQuant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TargetQuant.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法量化格式: " + value);
        }
    }

    private CompressStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return CompressStatus.fromWire(value);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法状态: " + value);
        }
    }
}
