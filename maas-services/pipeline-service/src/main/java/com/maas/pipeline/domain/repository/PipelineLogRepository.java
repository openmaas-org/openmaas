/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineRunLog;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 流水线日志仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineLogRepository {

    /** 追加日志。 */
    PipelineRunLog append(PipelineRunLog log);

    /** 查询序号之后的日志。 */
    List<PipelineRunLog> listAfter(String runId, String stageKey, long after, int limit);

    /** 按关键字检索日志。 */
    List<PipelineRunLog> search(String runId, String keyword, int limit);

    /** 查询指定时间之前的热日志（归档用）。 */
    List<PipelineRunLog> listBefore(OffsetDateTime cutoff, int limit);

    /** 按 ID 删除热日志。 */
    int deleteByIds(List<Long> ids);
}
