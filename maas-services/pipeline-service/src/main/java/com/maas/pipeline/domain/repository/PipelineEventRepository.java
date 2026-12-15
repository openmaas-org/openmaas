/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineStageEvent;

import java.util.List;

/**
 * 流水线事件仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineEventRepository {

    /** 追加事件。 */
    PipelineStageEvent append(PipelineStageEvent event);

    /** 查询指定序号之后的事件。 */
    List<PipelineStageEvent> listAfter(String runId, long after, int limit);
}
