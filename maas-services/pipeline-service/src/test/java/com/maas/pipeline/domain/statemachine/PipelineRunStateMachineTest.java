/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.statemachine;

import com.maas.pipeline.domain.vo.PipelineRunStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 运行状态机测试。 */
class PipelineRunStateMachineTest {

    @Test
    void allowsHappyPathAndRetry() {
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.DRAFT, PipelineRunStatus.PREFLIGHTED));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.PREFLIGHTED, PipelineRunStatus.QUEUED));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.QUEUED, PipelineRunStatus.RUNNING));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.RUNNING, PipelineRunStatus.FAILED));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.FAILED, PipelineRunStatus.QUEUED));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.QUEUED, PipelineRunStatus.RUNNING));
        assertDoesNotThrow(() -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.RUNNING, PipelineRunStatus.SUCCEEDED));
    }

    @Test
    void rejectsIllegalTransitions() {
        assertThrows(IllegalStateException.class, () -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.SUCCEEDED, PipelineRunStatus.RUNNING));
        assertThrows(IllegalStateException.class, () -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.DRAFT, PipelineRunStatus.RUNNING));
        assertThrows(IllegalStateException.class, () -> PipelineRunStateMachine.assertTransition(
                PipelineRunStatus.CANCELLED, PipelineRunStatus.QUEUED));
    }
}
