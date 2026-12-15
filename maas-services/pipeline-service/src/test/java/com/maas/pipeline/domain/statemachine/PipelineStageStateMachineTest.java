/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.statemachine;

import com.maas.pipeline.domain.vo.PipelineStageStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 阶段状态机测试。 */
class PipelineStageStateMachineTest {

    @Test
    void allowsRetryResetOnlyFromFailed() {
        assertDoesNotThrow(() -> PipelineStageStateMachine.assertTransition(
                PipelineStageStatus.FAILED, PipelineStageStatus.PENDING));
        assertThrows(IllegalStateException.class, () -> PipelineStageStateMachine.assertTransition(
                PipelineStageStatus.SUCCEEDED, PipelineStageStatus.PENDING));
        assertThrows(IllegalStateException.class, () -> PipelineStageStateMachine.assertTransition(
                PipelineStageStatus.PENDING, PipelineStageStatus.SUCCEEDED));
    }

    @Test
    void rejectsTerminalTransitions() {
        assertThrows(IllegalStateException.class, () -> PipelineStageStateMachine.assertTransition(
                PipelineStageStatus.SKIPPED, PipelineStageStatus.RUNNING));
        assertThrows(IllegalStateException.class, () -> PipelineStageStateMachine.assertTransition(
                PipelineStageStatus.CANCELLED, PipelineStageStatus.RUNNING));
    }
}
