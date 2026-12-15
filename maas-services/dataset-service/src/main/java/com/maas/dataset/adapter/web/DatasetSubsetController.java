/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.dataset.app.service.DatasetSubsetService;
import com.maas.dataset.domain.entity.DatasetSubset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集子集接口：列表/新建/更新/删除/从扫描导入。 */
@Tag(name = "数据集子集")
@RestController
@RequestMapping("/api/v1")
public class DatasetSubsetController {

    private final DatasetSubsetService subsetService;

    public DatasetSubsetController(DatasetSubsetService subsetService) {
        this.subsetService = subsetService;
    }

    /** 子集列表（当前数据集版本）。 */
    @Operation(summary = "数据集子集列表")
    @GetMapping("/datasets/{id}/subsets")
    public Result<List<Map<String, Object>>> list(@PathVariable Long id) {
        return Result.ok(subsetService.list(id).stream().map(this::toMap).toList());
    }

    /** 新建子集。 */
    @Operation(summary = "新建数据集子集")
    @PostMapping("/datasets/{id}/subsets")
    public Result<Map<String, Object>> create(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(toMap(subsetService.create(id, body)));
    }

    /** 更新子集。 */
    @Operation(summary = "更新数据集子集")
    @PutMapping("/datasets/{id}/subsets/{subsetId}")
    public Result<Map<String, Object>> update(@PathVariable Long id, @PathVariable Long subsetId,
                                              @RequestBody Map<String, Object> body) {
        return Result.ok(toMap(subsetService.update(subsetId, body)));
    }

    /** 删除子集。 */
    @Operation(summary = "删除数据集子集")
    @DeleteMapping("/datasets/{id}/subsets/{subsetId}")
    public Result<Void> delete(@PathVariable Long id, @PathVariable Long subsetId) {
        subsetService.delete(subsetId);
        return Result.ok();
    }

    /** 从扫描结果导入子集划分。 */
    @Operation(summary = "从扫描结果导入数据子集")
    @PostMapping("/datasets/{id}/subsets/import-scan")
    public Result<List<Map<String, Object>>> importFromScan(@PathVariable Long id) {
        return Result.ok(subsetService.importFromScan(id).stream().map(this::toMap).toList());
    }

    private Map<String, Object> toMap(DatasetSubset s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(s.getId()));
        m.put("datasetId", String.valueOf(s.getDatasetId()));
        m.put("datasetVersion", s.getDatasetVersion());
        m.put("name", s.getName());
        m.put("kind", s.getKind() == null ? null : s.getKind().wire());
        m.put("strategy", s.getStrategy() == null ? null : s.getStrategy().wire());
        m.put("selection", s.getSelectionJson());
        m.put("ratio", s.getRatio());
        m.put("sampleCount", s.getSampleCount());
        m.put("fileCount", s.getFileCount());
        m.put("sizeBytes", s.getSizeBytes());
        m.put("status", s.getStatus() == null ? null : s.getStatus().wire());
        m.put("materializedUri", s.getMaterializedUri());
        m.put("createdAt", s.getCreatedAt());
        m.put("updatedAt", s.getUpdatedAt());
        return m;
    }
}
