/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 基模拉取状态机：规范对齐与转换（ADR-0013）。 */
class ModelPullStateMachineTest {

    private final ModelPullStateMachine machine = ModelPullStateMachine.INSTANCE;

    @Test
    void conformsToNorms() {
        TaskLifecycleNorms.assertConforms(List.of(PullStatus.values()));
        machine.validate();
        assertFalse(PullStatus.FAILED.isTerminal());
        assertTrue(PullStatus.FAILED.retriable());
        assertTrue(PullStatus.ABANDONED.isTerminal());
        assertFalse(PullStatus.PAUSED.isTerminal());
    }

    @Test
    void transitions() {
        assertEquals(PullStatus.RUNNING, machine.transition(PullStatus.PENDING, PullEvent.ACCEPT));
        assertEquals(PullStatus.PAUSED, machine.transition(PullStatus.RUNNING, PullEvent.PAUSE));
        assertEquals(PullStatus.PENDING, machine.transition(PullStatus.PAUSED, PullEvent.RESUME));
        assertEquals(PullStatus.CANCELLED, machine.transition(PullStatus.PAUSED, PullEvent.CANCEL));
        assertEquals(PullStatus.SUCCEEDED, machine.transition(PullStatus.RUNNING, PullEvent.COMPLETE));
        assertEquals(PullStatus.FAILED, machine.transition(PullStatus.RUNNING, PullEvent.FAIL));
        assertEquals(PullStatus.PENDING, machine.transition(PullStatus.FAILED, PullEvent.RETRY));
        assertEquals(PullStatus.ABANDONED,
                machine.transition(PullStatus.FAILED, PullEvent.RETRY_EXHAUSTED));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(PullStatus.SUCCEEDED, PullEvent.FAIL));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(PullStatus.PENDING, PullEvent.COMPLETE));
    }

    @Test
    void terminalStatesAreNotRecoverable() {
        // 终态不可同任务回溯（ADR-0013 内核不变量）：取消/放弃不得 RETRY
        assertFalse(PullStatus.CANCELLED.retriable());
        assertFalse(PullStatus.ABANDONED.retriable());
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(PullStatus.CANCELLED, PullEvent.RETRY));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(PullStatus.ABANDONED, PullEvent.RETRY));
    }
}
