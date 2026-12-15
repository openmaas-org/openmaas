/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集血缘：当前版本来源 + 由本数据集派生的子版本列表。 */
@Service
public class DatasetLineageService {

    private final DatasetRepository datasetRepository;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DatasetLineageService(DatasetRepository datasetRepository,
                                 JdbcTemplate jdbcTemplate,
                                 ObjectMapper objectMapper) {
        this.datasetRepository = datasetRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /** 血缘：source=本数据集的 provenance（派生来源），derived=由本数据集派生的版本。 */
    public Map<String, Object> lineage(Long datasetId) {
        Dataset dataset = datasetRepository.findById(datasetId)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在: " + datasetId));
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> self = new LinkedHashMap<>();
        self.put("id", String.valueOf(dataset.getId()));
        self.put("name", dataset.getName());
        self.put("version", dataset.getVersion());
        self.put("provenance", json(dataset.getProvenanceJson()));
        out.put("self", self);
        out.put("derived", derivedChildren(datasetId));
        return out;
    }

    /** 是否存在"由本数据集派生"的未删除子数据集（删除守卫）。 */
    public boolean hasDerived(Long datasetId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dataset WHERE deleted = 0 AND provenance_json IS NOT NULL "
                        + "AND (provenance_json::jsonb ->> 'derivedFromDatasetId') = ?",
                Integer.class, String.valueOf(datasetId));
        return n != null && n > 0;
    }

    private List<Map<String, Object>> derivedChildren(Long datasetId) {
        return jdbcTemplate.queryForList(
                "SELECT id, name, version, status, is_latest, provenance_json, created_at FROM dataset "
                        + "WHERE deleted = 0 AND provenance_json IS NOT NULL "
                        + "AND (provenance_json::jsonb ->> 'derivedFromDatasetId') = ? "
                        + "ORDER BY created_at DESC",
                String.valueOf(datasetId)).stream().map(this::normalizeRow).toList();
    }

    private Map<String, Object> normalizeRow(Map<String, Object> row) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(row.get("id")));
        m.put("name", row.get("name"));
        m.put("version", row.get("version"));
        m.put("status", row.get("status"));
        m.put("isLatest", row.get("is_latest"));
        m.put("provenance", json(String.valueOf(row.get("provenance_json"))));
        m.put("createdAt", row.get("created_at"));
        return m;
    }

    private Object json(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(text);
        } catch (Exception ex) {  // noqa: BLE001
            return text;
        }
    }
}
