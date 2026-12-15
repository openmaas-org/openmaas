/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import com.maas.pipeline.domain.repository.PipelineLogRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 流水线日志服务。
 *
 * <p>分层：app。提供追加、分页读取和 SSE 游标读取。</p>
 */
@Service
public class PipelineLogService {

    private final PipelineLogRepository repository;

    public PipelineLogService(PipelineLogRepository repository) {
        this.repository = repository;
    }

    /** 追加日志。 */
    public void append(String runId, String stageKey, String line) {
        if (line == null || line.isBlank()) {
            return;
        }
        PipelineRunLog log = new PipelineRunLog();
        log.setTenantId(TenantContext.getTenantId());
        log.setRunId(runId);
        log.setStageKey(stageKey);
        log.setLine(line);
        repository.append(log);
    }

    /** 检索日志。 */
    public List<PipelineRunLog> search(String runId, String keyword, int limit) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        return repository.search(runId, keyword.trim(), limit);
    }

    /** 查询指定序号之后日志。 */
    public List<PipelineRunLog> listAfter(String runId, String stageKey, long after, int limit) {
        return repository.listAfter(runId, stageKey, after, limit);
    }
}
