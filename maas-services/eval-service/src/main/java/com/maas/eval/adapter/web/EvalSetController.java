/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.eval.adapter.web.dto.EvalSetCreateRequest;
import com.maas.eval.adapter.web.dto.EvalSetResponse;
import com.maas.eval.app.dto.EvalSetCreateCmd;
import com.maas.eval.app.service.EvalSetService;
import com.maas.eval.domain.entity.EvalSet;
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

/** 金标集接口。 */
@Tag(name = "金标集", description = "金标评测集的注册与查询")
@RestController
@RequestMapping("/api/v1/eval-sets")
public class EvalSetController {

    private static final Logger log = LoggerFactory.getLogger(EvalSetController.class);

    private final EvalSetService service;

    public EvalSetController(EvalSetService service) {
        this.service = service;
    }

    /** 注册金标集。 */
    @Operation(summary = "注册金标集", description = "注册 JSONL 金标集元信息（每行 input/expected）")
    @PostMapping
    public Result<EvalSetResponse> create(@Valid @RequestBody EvalSetCreateRequest request) {
        log.debug("[REST ENTRY] POST /api/v1/eval-sets code={} name={} storageUri={}",
                request.code(), request.name(), request.storageUri());
        EvalSet set = service.create(new EvalSetCreateCmd(request.code(), request.name(),
                request.taskType(), request.version(), request.rowCount(), request.datasetId(),
                request.storageUri(), request.checksum()));
        log.debug("[REST EXIT] POST /api/v1/eval-sets status=200 evalSetId={}", set.getId());
        return Result.ok(EvalWebAssembler.toSetResponse(set, tenantId()));
    }

    /** 分页查询。 */
    @Operation(summary = "分页查询金标集", description = "支持名称关键字")
    @GetMapping
    public Result<PageResult<EvalSetResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<EvalSet> result = service.page(keyword, page, size);
        List<EvalSetResponse> records = result.records().stream()
                .map(set -> EvalWebAssembler.toSetResponse(set, tenantId())).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /** 详情。 */
    @Operation(summary = "查询金标集详情", description = "按 ID 查询")
    @GetMapping("/{id}")
    public Result<EvalSetResponse> detail(@Parameter(description = "金标集 ID") @PathVariable Long id) {
        return Result.ok(EvalWebAssembler.toSetResponse(service.detail(id), tenantId()));
    }

    private long tenantId() {
        return TenantContext.getTenantId();
    }
}
