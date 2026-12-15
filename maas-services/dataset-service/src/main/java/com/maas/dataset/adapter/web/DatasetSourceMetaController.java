/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.RequirePermission;
import com.maas.dataset.adapter.web.dto.DatasetResponse;
import com.maas.dataset.adapter.web.dto.DatasetSourceMetaResponse;
import com.maas.dataset.app.service.DatasetQueryService;
import com.maas.dataset.infrastructure.rpc.DatasetSourceMetaClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 外部数据集源站元数据查询。 */
@Tag(name = "数据集源站元数据")
@RestController
@RequestMapping("/api/v1/datasets")
@RequirePermission(module = "dataset", action = "read")
public class DatasetSourceMetaController {

    private final DatasetSourceMetaClient client;
    private final DatasetQueryService queryService;

    public DatasetSourceMetaController(DatasetSourceMetaClient client, DatasetQueryService queryService) {
        this.client = client;
        this.queryService = queryService;
    }

    /** 查询 HuggingFace / ModelScope 数据集元数据。 */
    /** 检查同一来源仓库是否已注册。 */
    @Operation(summary = "按来源仓库查询已注册数据集")
    @GetMapping("/by-source")
    public Result<java.util.List<DatasetResponse>> bySource(
            @RequestParam(required = false) String source,
            @RequestParam String repoId) {
        return Result.ok(queryService.findBySource(source, repoId).stream()
                .map(dataset -> DatasetWebAssembler.toResponse(dataset, TenantContext.getTenantId()))
                .toList());
    }

    @Operation(summary = "查询数据集源站元数据")
    @GetMapping("/source-meta")
    public Result<DatasetSourceMetaResponse> sourceMeta(
            @Parameter(description = "来源: huggingface/modelscope") @RequestParam String source,
            @Parameter(description = "仓库 ID") @RequestParam String repoId) {
        DatasetSourceMetaClient.SourceMeta meta = client.query(source, repoId);
        return Result.ok(new DatasetSourceMetaResponse(meta.repoId(), meta.known(), meta.displayName(),
                meta.description(), meta.language(), meta.license(), meta.tags(), meta.modality(),
                meta.formats(), meta.splits(), meta.fileCount(), meta.totalBytes()));
    }
}
