/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.maas.common.core.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 数据集扫描事件落库（幂等 eventId）。 */
@Component
public class DatasetScanEventPort {

    private final JdbcTemplate jdbcTemplate;

    public DatasetScanEventPort(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 追加事件（自动生成 eventId）。 */
    public void append(Long taskId, String groupKey, String event, String fromWire, String toWire,
                       String operator, String detail) {
        append(taskId, groupKey, event, fromWire, toWire, operator, detail, null,
                com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr());
    }

    /** 追加事件（指定幂等 eventId；重复忽略）。 */
    public void append(Long taskId, String groupKey, String event, String fromWire, String toWire,
                       String operator, String detail, String eventId) {
        append(taskId, groupKey, event, fromWire, toWire, operator, detail, null, eventId);
    }

    /** 追加事件（含阶段 phase；重复忽略）。 */
    public void append(Long taskId, String groupKey, String event, String fromWire, String toWire,
                       String operator, String detail, String phase, String eventId) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO dataset_scan_event "
                            + "(id, tenant_id, task_id, group_key, event, from_wire, to_wire, operator, detail, phase, event_id, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now()) ON CONFLICT DO NOTHING",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),
                    TenantContext.getTenantId(), taskId, groupKey, event, fromWire, toWire, operator,
                    detail, phase, eventId);
        } catch (Exception ex) {  // noqa: BLE001
            org.slf4j.LoggerFactory.getLogger(getClass())
                    .warn("[DATASET SCAN EVENT] append failed task={} event={}: {}", taskId, event, ex.getMessage());
        }
    }
}
