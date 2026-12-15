/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.AssetVariantEvent;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.common.task.lifecycle.IllegalTransitionException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 变体状态机：隔离/重扫/禁用转换。 */
class AssetVariantStateMachineTest {

    private final AssetVariantStateMachine sm = AssetVariantStateMachine.INSTANCE;

    @Test
    void scanningToQuarantined() {
        assertEquals(AssetVariantStatus.QUARANTINED,
                sm.transition(AssetVariantStatus.SCANNING, AssetVariantEvent.QUARANTINE));
    }

    @Test
    void quarantinedRescanAndAbandon() {
        assertEquals(AssetVariantStatus.SCANNING,
                sm.transition(AssetVariantStatus.QUARANTINED, AssetVariantEvent.RESCAN));
        assertEquals(AssetVariantStatus.ABANDONED,
                sm.transition(AssetVariantStatus.QUARANTINED, AssetVariantEvent.ABANDON));
    }

    @Test
    void blockedAbandon() {
        assertEquals(AssetVariantStatus.ABANDONED,
                sm.transition(AssetVariantStatus.BLOCKED, AssetVariantEvent.ABANDON));
    }

    @Test
    void readyCannotAbandon() {
        assertThrows(IllegalTransitionException.class,
                () -> sm.transition(AssetVariantStatus.READY, AssetVariantEvent.ABANDON));
    }

    @Test
    void quarantinedNotSchedulable() {
        assertFalse(AssetVariantStatus.QUARANTINED.isTerminal());
    }
}
