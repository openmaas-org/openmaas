/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.minio.MinioTemplate;
import com.maas.dataset.app.service.DatasetIndexService;
import com.maas.dataset.app.support.Bm25;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.repository.DatasetIndexTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集检索索引接口（BM25 倒排索引）。 */
@Tag(name = "数据集检索索引", description = "构建 BM25 倒排索引与检索")
@RestController
@RequestMapping("/api/v1")
public class DatasetIndexController {

    private final DatasetIndexService indexService;
    private final DatasetIndexTaskRepository taskRepository;
    private final DatasetRepository datasetRepository;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;

    public DatasetIndexController(DatasetIndexService indexService,
                                 DatasetIndexTaskRepository taskRepository,
                                 DatasetRepository datasetRepository,
                                 MinioTemplate minioTemplate,
                                 ObjectMapper objectMapper) {
        this.indexService = indexService;
        this.taskRepository = taskRepository;
        this.datasetRepository = datasetRepository;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
    }

    /** 触发索引构建。 */
    @Operation(summary = "触发数据集检索索引构建")
    @PostMapping("/datasets/{id}/index")
    public Result<Map<String, Object>> trigger(@PathVariable Long id) {
        Dataset dataset = requireDataset(id);
        if (dataset.getStorageUri() == null || dataset.getStorageUri().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "数据集尚未导入，无法建索引");
        }
        String outputPrefix = dataset.getStorageUri().endsWith("/")
                ? dataset.getStorageUri() + "_index/" : dataset.getStorageUri() + "/_index/";
        DatasetIndexTask task = indexService.trigger(
                id, dataset.getVersion(), dataset.getStorageUri(), outputPrefix);
        return Result.ok(toTask(task));
    }

    /** 最近索引任务。 */
    @Operation(summary = "最近索引任务")
    @GetMapping("/datasets/{id}/index-task")
    public Result<Map<String, Object>> latest(@PathVariable Long id) {
        return Result.ok(taskRepository.findLatestByDataset(id).map(this::toTask).orElse(null));
    }

    /** 检索（BM25）。 */
    @Operation(summary = "数据集检索", description = "基于 BM25 倒排索引检索 topK")
    @GetMapping("/datasets/{id}/search")
    public Result<List<Map<String, Object>>> search(@PathVariable Long id,
                                                    @RequestParam("q") String query,
                                                    @RequestParam(defaultValue = "10") int topK) {
        Dataset dataset = requireDataset(id);
        String indexUri = dataset.getIndexUri();
        if (indexUri == null || indexUri.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "尚未构建索引");
        }
        JsonNode index = readIndex(indexUri);
        if (index == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "索引文件不存在或不可读");
        }
        return Result.ok(Bm25.search(index, query, Math.max(1, Math.min(topK, 50))));
    }

    private JsonNode readIndex(String uri) {
        try {
            String[] parsed = MinioTemplate.parseUri(uri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return objectMapper.readTree(in);
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    private Map<String, Object> toTask(DatasetIndexTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(t.getId()));
        m.put("datasetId", t.getDatasetId() == null ? null : String.valueOf(t.getDatasetId()));
        m.put("sourceVersion", t.getSourceVersion());
        m.put("kind", t.getKind());
        m.put("outputPrefix", t.getOutputPrefix());
        m.put("status", t.getStatus() == null ? null : t.getStatus().wire());
        m.put("progress", t.getProgress());
        m.put("retryCount", t.getRetryCount());
        m.put("errorMessage", t.getErrorMessage());
        m.put("indexUri", t.getIndexUri());
        m.put("reportJson", t.getReportJson());
        m.put("startedAt", t.getStartedAt());
        m.put("finishedAt", t.getFinishedAt());
        return m;
    }
}
