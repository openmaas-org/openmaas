/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.statemachine;

import com.maas.common.core.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 组件状态机转换。 */
class ComponentStateMachineTest {

    @Test
    void validTransitions() {
        assertEquals("deploying", ComponentStateMachine.next("start", "stopped"));
        assertEquals("deploying", ComponentStateMachine.next("restart", "running"));
        assertEquals("deploying", ComponentStateMachine.next("upgrade", "failed"));
        assertEquals("stopping", ComponentStateMachine.next("stop", "running"));
        assertEquals("removed", ComponentStateMachine.next("uninstall", "stopped"));
    }

    @Test
    void allowedActionsRespectNodeAndJob() {
        assertTrue(ComponentStateMachine.allowedActions("running", true, false, false)
                .containsAll(java.util.List.of("stop", "restart", "uninstall", "remove")));
        assertFalse(ComponentStateMachine.allowedActions("running", false, false, false)
                .contains("stop"));
        assertTrue(ComponentStateMachine.allowedActions("running", false, false, false)
                .contains("remove"));
        assertEquals(java.util.List.of("remove"),
                ComponentStateMachine.allowedActions("unknown", true, true, false));
        assertTrue(ComponentStateMachine.allowedActions("running", true, false, true)
                .stream().noneMatch("remove"::equals));
        assertFalse(ComponentStateMachine.allowedActions("running", true, false, true)
                .contains("uninstall"));
        assertTrue(ComponentStateMachine.allowedActions("stopped", true, false, true)
                .contains("remove"));
        assertFalse(ComponentStateMachine.allowedActions("running", true, false, true)
                .contains("remove"));
    }

    @Test
    void invalidTransitions() {
        assertThrows(BizException.class, () -> ComponentStateMachine.next("start", "running"));
        assertThrows(BizException.class, () -> ComponentStateMachine.next("stop", "stopped"));
        assertThrows(BizException.class, () -> ComponentStateMachine.next("uninstall", "removed"));
        assertFalse(ComponentStateMachine.allowed("start", "running"));
        assertTrue(ComponentStateMachine.allowed("stop", "deploying"));
    }
}
