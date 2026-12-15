/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.repository;

import com.maas.pipeline.domain.entity.PipelineStage;

import java.util.List;
import java.util.Optional;

/**
 * 流水线阶段仓储。
 *
 * <p>分层：domain。</p>
 */
public interface PipelineStageRepository {

    /** 保存。 */
    PipelineStage save(PipelineStage stage);

    /** 更新。 */
    void update(PipelineStage stage);

    /** 运行内全部阶段。 */
    List<PipelineStage> listByRunId(String runId);

    /** 按阶段键查询。 */
    Optional<PipelineStage> findByRunIdAndKey(String runId, String stageKey);
}
