/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** 拉取任务事件查询（只读，供详情时间线）。 */
@Service
public class ModelPullEventQueryService {

    private final JdbcTemplate jdbcTemplate;

    public ModelPullEventQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 按任务查询事件（升序）。
     *
     * @param taskId 任务 ID
     * @return 事件列表（event/fromWire/toWire/operator/detail/createdAt）
     */
    public List<Map<String, Object>> list(long taskId) {
        return jdbcTemplate.queryForList(
                "SELECT event, from_wire AS fromwire, to_wire AS towire, operator, detail, "
                        + "created_at AS createdat FROM model_pull_task_event "
                        + "WHERE task_id = ? ORDER BY id", taskId);
    }
}
