/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.common.core.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 收尾扫描阶段耗时记录与查询。
 *
 * <p>分层：app。按 (taskId, variant, phase) 记录开始/结束/耗时；进度上报时切换阶段。</p>
 */
@Service
public class ModelAssetScanStageService {

    private final JdbcTemplate jdbcTemplate;
    /** 每 (taskId|variant) 当前阶段，用于切换时收敛上一阶段。 */
    private final Map<String, String> lastPhase = new ConcurrentHashMap<>();

    public ModelAssetScanStageService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 记录/切换阶段（同阶段重复上报忽略）。 */
    public void recordPhase(long taskId, String variant, String phase) {
        if (phase == null || phase.isBlank()) {
            return;
        }
        String key = taskId + "|" + (variant == null ? "" : variant);
        String prev = lastPhase.get(key);
        if (phase.equals(prev)) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        if (prev != null) {
            closeStage(taskId, variant, prev, now);
        }
        try {
            jdbcTemplate.update(
                    "INSERT INTO model_asset_scan_stage "
                            + "(id, tenant_id, task_id, variant, phase, started_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (task_id, variant, phase) "
                            + "DO UPDATE SET started_at = excluded.started_at, finished_at = NULL, duration_ms = NULL",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),
                    TenantContext.getTenantId(), taskId, variant, phase, now);
            lastPhase.put(key, phase);
        } catch (Exception ignored) {  // noqa: BLE001
            // 记录失败不影响扫描
        }
    }

    /** 关闭某阶段并计算耗时。 */
    private void closeStage(long taskId, String variant, String phase, OffsetDateTime end) {
        try {
            jdbcTemplate.update(
                    "UPDATE model_asset_scan_stage SET finished_at = ?, "
                            + "duration_ms = CAST(EXTRACT(EPOCH FROM (? - started_at)) * 1000 AS INT) "
                            + "WHERE task_id = ? AND variant IS NOT DISTINCT FROM ? AND phase = ? "
                            + "AND finished_at IS NULL",
                    end, end, taskId, variant, phase);
        } catch (Exception ignored) {  // noqa: BLE001
            // ignore
        }
    }

    /** 任务结束：关闭该任务所有未完成阶段。 */
    public void closeTask(long taskId) {
        OffsetDateTime now = OffsetDateTime.now();
        try {
            jdbcTemplate.update(
                    "UPDATE model_asset_scan_stage SET finished_at = ?, "
                            + "duration_ms = CAST(EXTRACT(EPOCH FROM (? - started_at)) * 1000 AS INT) "
                            + "WHERE task_id = ? AND finished_at IS NULL",
                    now, now, taskId);
        } catch (Exception ignored) {  // noqa: BLE001
            // ignore
        }
        lastPhase.keySet().removeIf(k -> k.startsWith(taskId + "|"));
    }

    /** 查询任务下某变体的阶段（按开始时间）。 */
    public List<Map<String, Object>> listStages(long taskId, String variant) {
        return jdbcTemplate.queryForList(
                "SELECT phase, started_at, finished_at, duration_ms, detail "
                        + "FROM model_asset_scan_stage WHERE task_id = ? AND variant IS NOT DISTINCT FROM ? "
                        + "ORDER BY started_at",
                taskId, variant);
    }

    /** 查询任务下所有变体的阶段（批量，供收尾面板一次取回，避免按变体 N+1）。 */
    public List<Map<String, Object>> listStagesForTask(long taskId) {
        return jdbcTemplate.queryForList(
                "SELECT variant, phase, duration_ms FROM model_asset_scan_stage "
                        + "WHERE task_id = ? ORDER BY started_at",
                taskId);
    }
}
