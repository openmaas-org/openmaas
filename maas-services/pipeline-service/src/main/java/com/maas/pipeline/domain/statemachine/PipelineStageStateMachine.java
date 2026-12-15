/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.statemachine;

import com.maas.pipeline.domain.vo.PipelineStageStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 流水线阶段状态机。
 *
 * <p>分层：domain。失败重试通过 FAILED → PENDING 合法重置。</p>
 */
public final class PipelineStageStateMachine {

    private static final Map<PipelineStageStatus, Set<PipelineStageStatus>> ALLOWED =
            new EnumMap<>(PipelineStageStatus.class);

    static {
        ALLOWED.put(PipelineStageStatus.PENDING,
                EnumSet.of(PipelineStageStatus.RUNNING, PipelineStageStatus.SKIPPED,
                        PipelineStageStatus.CANCELLED));
        ALLOWED.put(PipelineStageStatus.RUNNING,
                EnumSet.of(PipelineStageStatus.SUCCEEDED, PipelineStageStatus.FAILED,
                        PipelineStageStatus.CANCELLED));
        ALLOWED.put(PipelineStageStatus.FAILED,
                EnumSet.of(PipelineStageStatus.PENDING, PipelineStageStatus.CANCELLED));
        ALLOWED.put(PipelineStageStatus.SUCCEEDED, EnumSet.noneOf(PipelineStageStatus.class));
        ALLOWED.put(PipelineStageStatus.SKIPPED, EnumSet.noneOf(PipelineStageStatus.class));
        ALLOWED.put(PipelineStageStatus.CANCELLED, EnumSet.noneOf(PipelineStageStatus.class));
    }

    private PipelineStageStateMachine() {
    }

    /**
     * 断言阶段状态流转合法。
     *
     * @param from 当前状态
     * @param to 目标状态
     * @throws IllegalStateException 非法流转
     */
    public static void assertTransition(PipelineStageStatus from, PipelineStageStatus to) {
        if (from == to) {
            return;
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new IllegalStateException("illegal pipeline stage transition: " + from + " -> " + to);
        }
    }
}
