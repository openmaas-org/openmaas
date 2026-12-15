/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.entity;

import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 构建任务状态机转换表测试（ADR-0012）。 */
class BuildTaskStateMachineTest {

    @Test
    void legalTransitions() {
        assertEquals(BuildStatus.RUNNING, BuildTaskStateMachine.target(BuildStatus.PENDING, BuildEvent.RESOURCE_ACQUIRED));
        assertEquals(BuildStatus.SUCCEEDED, BuildTaskStateMachine.target(BuildStatus.RUNNING, BuildEvent.PUSH_OK));
        assertEquals(BuildStatus.FAILED, BuildTaskStateMachine.target(BuildStatus.RUNNING, BuildEvent.BUILD_FAIL));
        assertEquals(BuildStatus.CANCELLED, BuildTaskStateMachine.target(BuildStatus.RUNNING, BuildEvent.CANCEL));
        assertEquals(BuildStatus.PENDING, BuildTaskStateMachine.target(BuildStatus.FAILED, BuildEvent.RETRY));
        assertEquals(BuildStatus.ABANDONED, BuildTaskStateMachine.target(BuildStatus.FAILED, BuildEvent.RETRY_EXHAUSTED));
        assertEquals(BuildStatus.ABANDONED, BuildTaskStateMachine.target(BuildStatus.PENDING, BuildEvent.REJECT));
        assertEquals(BuildStatus.QUEUED, BuildTaskStateMachine.target(BuildStatus.PENDING, BuildEvent.ACCEPT));
    }

    @Test
    void illegalTransitionsRejected() {
        assertNull(BuildTaskStateMachine.target(BuildStatus.SUCCEEDED, BuildEvent.RETRY));
        assertNull(BuildTaskStateMachine.target(BuildStatus.PENDING, BuildEvent.PUSH_OK));
        assertNull(BuildTaskStateMachine.target(BuildStatus.CANCELLED, BuildEvent.CANCEL));
        assertFalse(BuildTaskStateMachine.can(BuildStatus.SUCCEEDED, BuildEvent.BUILD_FAIL));
        assertThrows(IllegalStateException.class,
                () -> BuildTaskStateMachine.require(BuildStatus.SUCCEEDED, BuildEvent.RETRY));
    }

    @Test
    void terminalExcludesFailed() {
        assertTrue(BuildStatus.SUCCEEDED.isTerminal());
        assertTrue(BuildStatus.CANCELLED.isTerminal());
        assertTrue(BuildStatus.ABANDONED.isTerminal());
        assertFalse(BuildStatus.FAILED.isTerminal());
        assertFalse(BuildStatus.RUNNING.isTerminal());
    }
}
