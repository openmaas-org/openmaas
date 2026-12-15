/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.dataset.adapter.web.dto.DatasetEstimateResponse;
import com.maas.dataset.infrastructure.rpc.DatasetEstimateClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.maas.common.web.security.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 数据集导入前体积估算（代理 HF API）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "数据集估算", description = "导入前读取 HF 数据集文件大小")
@RestController
@RequestMapping("/api/v1")
@RequirePermission(module = "dataset", action = "read")
public class DatasetEstimateController {

    private final DatasetEstimateClient estimateClient;

    public DatasetEstimateController(DatasetEstimateClient estimateClient) {
        this.estimateClient = estimateClient;
    }

    /**
     * 估算数据集体积。
     *
     * @param repoId 仓库 ID
     * @param subset 子集，可空
     * @param split  拆分，可空
     * @return 估算结果
     */
    @Operation(summary = "数据集体积估算", description = "读取 HF 数据集文件大小，用于导入前提示")
    @GetMapping("/dataset-import-estimates")
    public Result<DatasetEstimateResponse> estimate(
            @RequestParam String repoId,
            @RequestParam(required = false) String subset,
            @RequestParam(required = false) String split) {
        DatasetEstimateClient.Estimate estimate = estimateClient.estimate(repoId, subset, split);
        List<DatasetEstimateResponse.FileSize> files = estimate.largeFiles().stream()
                .map(f -> new DatasetEstimateResponse.FileSize(f.path(), f.size()))
                .toList();
        return Result.ok(new DatasetEstimateResponse(estimate.repoId(), estimate.known(),
                estimate.fileCount(), estimate.totalBytes(), files));
    }
}
