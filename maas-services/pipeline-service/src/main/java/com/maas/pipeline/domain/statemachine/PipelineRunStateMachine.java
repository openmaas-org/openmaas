/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.statemachine;

import com.maas.pipeline.domain.vo.PipelineRunStatus;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 流水线运行状态机。
 *
 * <p>分层：domain。显式白名单流转，禁止隐式修改状态。</p>
 */
public final class PipelineRunStateMachine {

    private static final Map<PipelineRunStatus, Set<PipelineRunStatus>> ALLOWED =
            new EnumMap<>(PipelineRunStatus.class);

    static {
        ALLOWED.put(PipelineRunStatus.DRAFT,
                EnumSet.of(PipelineRunStatus.PREFLIGHTED, PipelineRunStatus.CANCELLED));
        ALLOWED.put(PipelineRunStatus.PREFLIGHTED,
                EnumSet.of(PipelineRunStatus.DRAFT, PipelineRunStatus.QUEUED,
                        PipelineRunStatus.CANCELLED));
        ALLOWED.put(PipelineRunStatus.QUEUED,
                EnumSet.of(PipelineRunStatus.RUNNING, PipelineRunStatus.FAILED,
                        PipelineRunStatus.CANCELLED));
        ALLOWED.put(PipelineRunStatus.RUNNING,
                EnumSet.of(PipelineRunStatus.RUNNING, PipelineRunStatus.QUEUED,
                        PipelineRunStatus.SUCCEEDED, PipelineRunStatus.FAILED,
                        PipelineRunStatus.CANCELLED));
        ALLOWED.put(PipelineRunStatus.FAILED,
                EnumSet.of(PipelineRunStatus.QUEUED, PipelineRunStatus.CANCELLED));
        ALLOWED.put(PipelineRunStatus.SUCCEEDED, EnumSet.noneOf(PipelineRunStatus.class));
        ALLOWED.put(PipelineRunStatus.CANCELLED, EnumSet.noneOf(PipelineRunStatus.class));
    }

    private PipelineRunStateMachine() {
    }

    /**
     * 断言状态流转合法。
     *
     * @param from 当前状态
     * @param to 目标状态
     * @throws IllegalStateException 非法流转
     */
    public static void assertTransition(PipelineRunStatus from, PipelineRunStatus to) {
        if (from == to) {
            return;
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new IllegalStateException("illegal pipeline run transition: " + from + " -> " + to);
        }
    }
}
