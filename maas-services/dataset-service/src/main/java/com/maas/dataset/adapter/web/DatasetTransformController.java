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
import com.maas.dataset.app.service.DatasetLineageService;
import com.maas.dataset.app.service.DatasetTransformService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetSubset;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetSubsetRepository;
import com.maas.dataset.domain.repository.DatasetTransformTaskRepository;
import com.maas.dataset.domain.vo.DatasetSubsetKind;
import com.maas.dataset.domain.vo.DatasetSubsetStrategy;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集派生处理接口（产出派生新版本）。 */
@Tag(name = "数据集派生处理", description = "解压/转换/去重/脱敏/split → 派生版本")
@RestController
@RequestMapping("/api/v1")
public class DatasetTransformController {

    private final DatasetTransformService transformService;
    private final DatasetTransformTaskRepository taskRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetLineageService lineageService;
    private final DatasetSubsetRepository subsetRepository;
    private final ObjectMapper objectMapper;

    public DatasetTransformController(DatasetTransformService transformService,
                                      DatasetTransformTaskRepository taskRepository,
                                      DatasetRepository datasetRepository,
                                      DatasetLineageService lineageService,
                                      DatasetSubsetRepository subsetRepository,
                                      ObjectMapper objectMapper) {
        this.transformService = transformService;
        this.taskRepository = taskRepository;
        this.datasetRepository = datasetRepository;
        this.lineageService = lineageService;
        this.subsetRepository = subsetRepository;
        this.objectMapper = objectMapper;
    }

    /** 触发派生处理。 */
    @Operation(summary = "触发数据集派生处理")
    @PostMapping("/datasets/{id}/transform")
    public Result<Map<String, Object>> trigger(@PathVariable Long id,
                                               @RequestBody(required = false) Map<String, Object> body) {
        Object ops = body == null ? null : body.get("operations");
        if (!(ops instanceof List) || ((List<?>) ops).isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "缺少 operations（操作列表）");
        }
        return triggerOps(requireDataset(id), ops);
    }

    /** 物化训练版本：支持 ratios，或按 dataset_subset 配方生成 data/train|val|test。 */
    @Operation(summary = "物化训练版本")
    @PostMapping("/datasets/{id}/training-version")
    public Result<Map<String, Object>> materializeTrainingVersion(
            @PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        Dataset src = requireDataset(id);
        Object subsets = body == null ? null : body.get("subsets");
        Map<String, Object> op = subsets instanceof Map<?, ?> m && !m.isEmpty()
                ? opFromSubsets(src, m)
                : splitOp(parseRatios(body));
        return triggerOps(src, List.of(op));
    }

    /** 生成 split 操作；比例不足 1 时丢弃剩余行。 */
    private Map<String, Object> splitOp(Map<String, Double> ratios) {
        double sum = ratios.values().stream().mapToDouble(Double::doubleValue).sum();
        if (sum <= 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "ratios 之和必须 > 0");
        }
        if (sum > 1.000001) {
            throw new BizException(ErrorCode.INVALID_PARAM, "ratios 之和不能 > 1");
        }
        if (sum < 0.999999) {
            ratios.put("__unused", 1.0 - sum);
        }
        return Map.of("type", "split", "ratios", ratios);
    }

    /** 解析 ratios；缺省 0.8/0.1/0.1。 */
    private Map<String, Double> parseRatios(Map<String, Object> body) {
        Object raw = body == null ? null : body.get("ratios");
        Map<String, Double> ratios = new java.util.LinkedHashMap<>();
        ratios.put("train", 0.8);
        ratios.put("val", 0.1);
        ratios.put("test", 0.1);
        if (raw instanceof Map<?, ?> m && !m.isEmpty()) {
            ratios.clear();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                try {
                    ratios.put(String.valueOf(e.getKey()), Double.parseDouble(String.valueOf(e.getValue())));
                } catch (NumberFormatException ex) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "ratios 非法: " + e.getKey());
                }
            }
        }
        return ratios;
    }

    /** 按 dataset_subset 配方生成操作：ratio 走 split，directory 走 copy-splits。 */
    private Map<String, Object> opFromSubsets(Dataset src, Map<?, ?> subsets) {
        Map<String, Double> ratios = new java.util.LinkedHashMap<>();
        Map<String, String> directories = new java.util.LinkedHashMap<>();
        Map<String, List<String>> files = new java.util.LinkedHashMap<>();
        Map<String, String> ids = new java.util.LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : subsets.entrySet()) {
            String split = String.valueOf(entry.getKey());
            if (!List.of("train", "val", "test").contains(split)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "训练版本仅支持 train/val/test: " + split);
            }
            Long subsetId;
            try {
                subsetId = Long.parseLong(String.valueOf(entry.getValue()));
            } catch (NumberFormatException ex) {
                throw new BizException(ErrorCode.INVALID_PARAM, "subsetId 非法: " + entry.getValue());
            }
            DatasetSubset subset = subsetRepository.findById(subsetId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "子集不存在: " + subsetId));
            if (!src.getId().equals(subset.getDatasetId())
                    || !src.getVersion().equals(subset.getDatasetVersion())) {
                throw new BizException(ErrorCode.INVALID_PARAM, "子集不属于当前数据集版本: " + subsetId);
            }
            DatasetSubsetKind expected = switch (split) {
                case "train" -> DatasetSubsetKind.TRAIN;
                case "val" -> DatasetSubsetKind.VAL;
                default -> DatasetSubsetKind.TEST;
            };
            if (subset.getKind() != expected) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "子集 kind 必须为 " + split + ": " + subsetId);
            }
            ids.put(split, String.valueOf(subsetId));
            if (subset.getStrategy() == DatasetSubsetStrategy.RATIO && subset.getRatio() != null) {
                ratios.put(split, subset.getRatio().doubleValue());
            } else if (subset.getStrategy() == DatasetSubsetStrategy.DIRECTORY
                    && subset.getName() != null) {
                directories.put(split, subsetDirectory(subset));
            } else if (subset.getStrategy() == DatasetSubsetStrategy.MANUAL) {
                List<String> selected = subsetFiles(subset);
                if (selected.isEmpty()) {
                    throw new BizException(ErrorCode.INVALID_PARAM,
                            "manual 子集缺少 files: " + subsetId);
                }
                files.put(split, selected);
            } else {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "子集仅支持 ratio/directory/manual 策略: " + subsetId);
            }
        }
        int kinds = (ratios.isEmpty() ? 0 : 1) + (directories.isEmpty() ? 0 : 1)
                + (files.isEmpty() ? 0 : 1);
        if (kinds > 1) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "ratio/directory/manual 子集不能混合");
        }
        if (!directories.isEmpty()) {
            Map<String, Object> op = new java.util.LinkedHashMap<>();
            op.put("type", "copy-splits");
            op.put("directories", directories);
            op.put("subsets", ids);
            return op;
        }
        if (!files.isEmpty()) {
            Map<String, Object> op = new java.util.LinkedHashMap<>();
            op.put("type", "copy-files");
            op.put("files", files);
            op.put("subsets", ids);
            return op;
        }
        Map<String, Object> op = new java.util.LinkedHashMap<>(splitOp(ratios));
        op.put("subsets", ids);
        return op;
    }

    /** manual 子集文件列表：selection.files。 */
    private List<String> subsetFiles(DatasetSubset subset) {
        if (subset.getSelectionJson() == null) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(subset.getSelectionJson());
            List<String> out = new java.util.ArrayList<>();
            for (JsonNode file : node.path("files")) {
                String value = file.asText("");
                if (!value.isBlank()) {
                    out.add(value);
                }
            }
            return out;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /** directory 子集源目录：selection.directory，缺省 subset.name。 */
    private String subsetDirectory(DatasetSubset subset) {
        String dir = subset.getName();
        if (subset.getSelectionJson() != null) {
            try {
                JsonNode node = objectMapper.readTree(subset.getSelectionJson());
                String configured = node.path("directory").asText("");
                if (!configured.isBlank()) {
                    dir = configured;
                }
            } catch (Exception ignored) {
                // 回退名称
            }
        }
        return dir;
    }

    /** 公共派生触发：计算输出前缀并入队。 */
    private Result<Map<String, Object>> triggerOps(Dataset src, Object ops) {
        int srcVer = src.getVersion() == null ? 1 : src.getVersion();
        int outVer = datasetRepository.findVersions(src.getName()).stream()
                .map(Dataset::getVersion)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(srcVer) + 1;
        String srcUri = src.getStorageUri();
        if (srcUri == null || srcUri.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "数据集尚未导入，无法派生");
        }
        String srcPrefix = srcUri.endsWith("/") ? srcUri
                : srcUri.substring(0, srcUri.lastIndexOf('/') + 1);
        String outPrefix = srcPrefix.replaceFirst("/v" + srcVer + "/", "/v" + outVer + "/");
        if (outPrefix.equals(srcPrefix)) {
            outPrefix = srcPrefix + "derived-v" + outVer + "/";
        }
        String opsJson;
        try {
            opsJson = objectMapper.writeValueAsString(ops);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "operations 序列化失败");
        }
        DatasetTransformTask task = transformService.trigger(
                src.getId(), src.getVersion(), srcPrefix, outPrefix, opsJson);
        return Result.ok(toTask(task));
    }

    /** 最近一次派生任务。 */
    @Operation(summary = "最近派生任务")
    @GetMapping("/datasets/{id}/transform-task")
    public Result<Map<String, Object>> latest(@PathVariable Long id) {
        return Result.ok(taskRepository.findLatestByDataset(id).map(this::toTask).orElse(null));
    }

    /** 派生任务历史（按时间倒序）。 */
    @Operation(summary = "数据集派生任务历史")
    @GetMapping("/datasets/{id}/transform-tasks")
    public Result<List<Map<String, Object>>> history(@PathVariable Long id) {
        requireDataset(id);
        return Result.ok(taskRepository.listByDataset(id).stream().map(this::toTask).toList());
    }

    /** 数据集血缘：派生来源 + 由本数据集派生的版本。 */
    @Operation(summary = "数据集血缘")
    @GetMapping("/datasets/{id}/lineage")
    public Result<Map<String, Object>> lineage(@PathVariable Long id) {
        return Result.ok(lineageService.lineage(id));
    }

    /** 派生任务详情。 */
    @Operation(summary = "派生任务详情")
    @GetMapping("/dataset-transform-tasks/{id}")
    public Result<Map<String, Object>> task(@PathVariable Long id) {
        DatasetTransformTask t = taskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "派生任务不存在: " + id));
        return Result.ok(toTask(t));
    }

    /** 取消派生任务。 */
    @Operation(summary = "取消派生任务")
    @PostMapping("/dataset-transform-tasks/{id}/cancel")
    public Result<Map<String, Object>> cancel(@PathVariable Long id) {
        return Result.ok(toTask(transformService.cancel(id, "cancelled by user")));
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    private Map<String, Object> toTask(DatasetTransformTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(t.getId()));
        m.put("datasetId", t.getDatasetId() == null ? null : String.valueOf(t.getDatasetId()));
        m.put("sourceVersion", t.getSourceVersion());
        m.put("outputPrefix", t.getOutputPrefix());
        m.put("status", t.getStatus() == null ? null : t.getStatus().wire());
        m.put("progress", t.getProgress());
        m.put("retryCount", t.getRetryCount());
        m.put("errorMessage", t.getErrorMessage());
        m.put("reportJson", t.getReportJson());
        m.put("derivedDatasetId", t.getDerivedDatasetId() == null ? null
                : String.valueOf(t.getDerivedDatasetId()));
        m.put("startedAt", t.getStartedAt());
        m.put("finishedAt", t.getFinishedAt());
        return m;
    }
}
