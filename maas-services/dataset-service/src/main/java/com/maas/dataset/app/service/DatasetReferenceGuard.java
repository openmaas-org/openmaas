/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 数据集引用守卫：派生（物化/转换）数据集对其**源数据集**建立引用，源不可在仍有后代时被删除/回收。
 *
 * <p>分层：app。**任何对象 GC / 硬删除在移除某数据集前缀前，必须先调用本守卫**（传递式：含多层派生）。</p>
 */
@Service
public class DatasetReferenceGuard {

    private final JdbcTemplate jdbcTemplate;

    public DatasetReferenceGuard(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 是否存在直接/间接派生的未删除子数据集（传递式）。 */
    public boolean hasDescendants(Long datasetId) {
        Set<Long> visited = new HashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(datasetId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            if (!visited.add(cur)) {
                continue;
            }
            for (Long child : children(cur)) {
                if (!visited.contains(child)) {
                    queue.add(child);
                }
            }
        }
        visited.remove(datasetId);
        return !visited.isEmpty();
    }

    /** 后代数量（传递式，含直接与间接）。 */
    public int descendantCount(Long datasetId) {
        Set<Long> visited = new HashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(datasetId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            if (!visited.add(cur)) {
                continue;
            }
            for (Long child : children(cur)) {
                if (!visited.contains(child)) {
                    queue.add(child);
                }
            }
        }
        visited.remove(datasetId);
        return visited.size();
    }

    /** 有后代则拒绝（删除/回收前置校验）。 */
    public void assertNotReferenced(Long datasetId) {
        if (hasDescendants(datasetId)) {
            throw new BizException(ErrorCode.DATA_CONFLICT,
                    "存在由其派生的数据集（物化/派生产物），请先处理派生子集后再删除/回收");
        }
    }

    private List<Long> children(Long datasetId) {
        return jdbcTemplate.query(
                "SELECT id FROM dataset WHERE deleted = 0 AND provenance_json IS NOT NULL "
                        + "AND (provenance_json::jsonb ->> 'derivedFromDatasetId') = ?",
                (rs, rowNum) -> rs.getLong("id"), String.valueOf(datasetId));
    }

    /** 供诊断/GC 使用：源 → 后代。 */
    public Map<String, Object> describe(Long datasetId) {
        return Map.of("dataset_id", datasetId, "descendant_count", descendantCount(datasetId),
                "referenced", hasDescendants(datasetId));
    }
}
