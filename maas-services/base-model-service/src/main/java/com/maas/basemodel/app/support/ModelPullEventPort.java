/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.task.lifecycle.TaskEventPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 拉取任务事件追加：写入 model_pull_task_event（失败不影响主流程）。 */
@Component
public class ModelPullEventPort implements TaskEventPort {

    private static final Logger log = LoggerFactory.getLogger(ModelPullEventPort.class);

    private final JdbcTemplate jdbcTemplate;

    public ModelPullEventPort(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void append(long taskId, String event, String fromWire, String toWire,
                       String operator, String detail, String eventId) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO model_pull_task_event "
                            + "(id, tenant_id, task_id, event, from_wire, to_wire, operator, detail, event_id, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),
                    TenantContext.getTenantId(), taskId, event, fromWire, toWire, operator, detail, eventId);
        } catch (Exception ex) {  // noqa: BLE001 - 事件失败不影响主流程
            log.warn("[PULL EVENT] append failed task={} event={}: {}", taskId, event, ex.getMessage());
        }
    }
}
