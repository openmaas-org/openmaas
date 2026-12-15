/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.vo.PipelineStageKey;

/**
 * 流水线阶段处理器。
 *
 * <p>分层：app/executor。每个阶段实现幂等、复用与取消语义。</p>
 */
public interface PipelineStageHandler {

    /** 处理的阶段。 */
    PipelineStageKey stageKey();

    /**
     * 执行阶段。
     *
     * @param run 运行
     * @param stage 阶段
     * @return 执行结果
     */
    StageResult execute(PipelineRun run, PipelineStage stage);

    /**
     * 请求取消当前阶段。
     *
     * @param run 运行
     * @param stage 阶段
     */
    default void cancel(PipelineRun run, PipelineStage stage) {
        // 默认无外部副作用
    }

    /**
     * 阶段结果。
     *
     * @param sourceType 产物类型
     * @param sourceId 产物 ID
     * @param reused 是否复用
     * @param metricsJson 指标 JSON
     */
    record StageResult(String sourceType, Long sourceId, boolean reused, String metricsJson) {
    }
}
