/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetSubset;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetSubsetRepository;
import com.maas.dataset.domain.vo.DatasetSubsetKind;
import com.maas.dataset.domain.vo.DatasetSubsetStatus;
import com.maas.dataset.domain.vo.DatasetSubsetStrategy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 数据集子集管理：CRUD + 从扫描结果导入划分。 */
@Service
public class DatasetSubsetService {

    private static final BigDecimal MAX_RATIO = BigDecimal.ONE;

    private final DatasetSubsetRepository subsetRepository;
    private final DatasetRepository datasetRepository;
    private final ObjectMapper objectMapper;

    public DatasetSubsetService(DatasetSubsetRepository subsetRepository,
                                DatasetRepository datasetRepository,
                                ObjectMapper objectMapper) {
        this.subsetRepository = subsetRepository;
        this.datasetRepository = datasetRepository;
        this.objectMapper = objectMapper;
    }

    /** 列出数据集当前版本的子集。 */
    public List<DatasetSubset> list(Long datasetId) {
        Dataset dataset = requireDataset(datasetId);
        return subsetRepository.list(datasetId, dataset.getVersion());
    }

    /** 新建子集。 */
    @Transactional
    public DatasetSubset create(Long datasetId, Map<String, Object> body) {
        Dataset dataset = requireDataset(datasetId);
        String name = str(body.get("name"));
        if (name == null || name.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "子集名称不能为空");
        }
        if (subsetRepository.findByName(datasetId, dataset.getVersion(), name).isPresent()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "子集已存在: " + name);
        }
        DatasetSubsetStrategy strategy = parseStrategy(str(body.get("strategy")));
        BigDecimal ratio = decimal(body.get("ratio"));
        validateStrategy(strategy, ratio);
        DatasetSubset subset = new DatasetSubset();
        subset.setDatasetId(datasetId);
        subset.setDatasetVersion(dataset.getVersion());
        subset.setName(name);
        subset.setKind(parseKind(str(body.get("kind")), name));
        subset.setStrategy(strategy);
        subset.setRatio(ratio);
        subset.setSelectionJson(selectionJson(body, ratio, strategy, name));
        subset.setStatus(DatasetSubsetStatus.DEFINED);
        subset.setSampleCount(estimateSamples(dataset, ratio));
        return subsetRepository.save(subset);
    }

    /** 更新子集。 */
    @Transactional
    public DatasetSubset update(Long subsetId, Map<String, Object> body) {
        DatasetSubset subset = requireSubset(subsetId);
        if (body.containsKey("name")) {
            String name = str(body.get("name"));
            if (name == null || name.isBlank()) {
                throw new BizException(ErrorCode.INVALID_PARAM, "子集名称不能为空");
            }
            subset.setName(name);
        }
        if (body.containsKey("kind")) {
            subset.setKind(parseKind(str(body.get("kind")), subset.getName()));
        }
        if (body.containsKey("strategy")) {
            subset.setStrategy(parseStrategy(str(body.get("strategy"))));
        }
        if (body.containsKey("ratio")) {
            subset.setRatio(decimal(body.get("ratio")));
        }
        validateStrategy(subset.getStrategy(), subset.getRatio());
        subset.setSelectionJson(selectionJson(body, subset.getRatio(), subset.getStrategy(), subset.getName()));
        Dataset dataset = requireDataset(subset.getDatasetId());
        subset.setSampleCount(estimateSamples(dataset, subset.getRatio()));
        subsetRepository.update(subset);
        return subset;
    }

    /** 删除子集。 */
    @Transactional
    public void delete(Long subsetId) {
        requireSubset(subsetId);
        subsetRepository.delete(subsetId);
    }

    /** 从扫描结果（split_json.structure.splits）导入子集划分（已存在则跳过）。 */
    @Transactional
    public List<DatasetSubset> importFromScan(Long datasetId) {
        Dataset dataset = requireDataset(datasetId);
        JsonNode splits = readSplits(dataset.getSplitJson());
        if (splits == null || splits.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "扫描结果无子集划分，请先执行扫描分析");
        }
        List<DatasetSubset> created = new ArrayList<>();
        for (JsonNode s : splits) {
            String name = s.path("name").asText(null);
            if (name == null || name.isBlank()) {
                continue;
            }
            if (subsetRepository.findByName(datasetId, dataset.getVersion(), name).isPresent()) {
                continue;
            }
            DatasetSubset subset = new DatasetSubset();
            subset.setDatasetId(datasetId);
            subset.setDatasetVersion(dataset.getVersion());
            subset.setName(name);
            subset.setKind(parseKind(null, name));
            subset.setStrategy(DatasetSubsetStrategy.DIRECTORY);
            subset.setSampleCount(s.path("samples").isNumber() ? s.path("samples").asLong() : null);
            subset.setStatus(DatasetSubsetStatus.DEFINED);
            created.add(subsetRepository.save(subset));
        }
        return created;
    }

    private JsonNode readSplits(String splitJson) {
        if (splitJson == null || splitJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(splitJson).path("splits");
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private Long estimateSamples(Dataset dataset, BigDecimal ratio) {
        if (ratio == null || dataset.getStatsJson() == null || dataset.getStatsJson().isBlank()) {
            return null;
        }
        try {
            JsonNode stats = objectMapper.readTree(dataset.getStatsJson());
            if (stats.path("totalRows").isNumber()) {
                return Math.round(stats.path("totalRows").asLong() * ratio.doubleValue());
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
        return null;
    }

    private String selectionJson(Map<String, Object> body, BigDecimal ratio,
                                 DatasetSubsetStrategy strategy, String name) {
        Object selection = body.containsKey("selection") ? body.get("selection") : body.get("selectionJson");
        if (selection != null) {
            try {
                return objectMapper.writeValueAsString(selection);
            } catch (Exception ex) {  // noqa: BLE001
                throw new BizException(ErrorCode.INVALID_PARAM, "selection 不是合法 JSON");
            }
        }
        if (strategy == DatasetSubsetStrategy.DIRECTORY) {
            String directory = str(body.get("directory"));
            if (directory == null || directory.isBlank()) {
                directory = name;
            }
            if (directory == null || directory.isBlank() || directory.contains("..")) {
                throw new BizException(ErrorCode.INVALID_PARAM, "directory 非法");
            }
            try {
                return objectMapper.writeValueAsString(Map.of(
                        "strategy", "directory", "directory", directory));
            } catch (Exception ex) {  // noqa: BLE001
                throw new BizException(ErrorCode.INVALID_PARAM, "directory 序列化失败");
            }
        }
        if (ratio != null) {
            return "{\"strategy\":\"ratio\",\"ratio\":" + ratio.toPlainString() + "}";
        }
        return null;
    }

    private void validateStrategy(DatasetSubsetStrategy strategy, BigDecimal ratio) {
        if (strategy == DatasetSubsetStrategy.RATIO
                && (ratio == null || ratio.signum() <= 0 || ratio.compareTo(MAX_RATIO) > 0)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "ratio 策略需 0 < ratio ≤ 1");
        }
    }

    private DatasetSubsetKind parseKind(String kind, String name) {
        if (kind != null && !kind.isBlank()) {
            return DatasetSubsetKind.fromWire(kind);
        }
        return switch (name == null ? "" : name.toLowerCase()) {
            case "train", "training" -> DatasetSubsetKind.TRAIN;
            case "val", "valid", "validation", "dev" -> DatasetSubsetKind.VAL;
            case "test" -> DatasetSubsetKind.TEST;
            default -> DatasetSubsetKind.CUSTOM;
        };
    }

    private DatasetSubsetStrategy parseStrategy(String strategy) {
        if (strategy == null || strategy.isBlank()) {
            return DatasetSubsetStrategy.RATIO;
        }
        try {
            return DatasetSubsetStrategy.fromWire(strategy);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未知划分策略: " + strategy);
        }
    }

    private Dataset requireDataset(Long datasetId) {
        return datasetRepository.findById(datasetId)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在: " + datasetId));
    }

    private DatasetSubset requireSubset(Long subsetId) {
        return subsetRepository.findById(subsetId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "子集不存在: " + subsetId));
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static BigDecimal decimal(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (NumberFormatException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "ratio 非法: " + v);
        }
    }
}
