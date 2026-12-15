/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import com.maas.dataset.domain.vo.DatasetScanStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据集收尾扫描任务状态机测试。 */
class DatasetScanStateMachineTest {

    private final DatasetScanStateMachine machine = DatasetScanStateMachine.INSTANCE;

    @Test
    void conformsToNorms() {
        TaskLifecycleNorms.assertConforms(List.of(DatasetScanStatus.values()));
        machine.validate();
        assertFalse(DatasetScanStatus.FAILED.isTerminal());
        assertTrue(DatasetScanStatus.FAILED.retriable());
        assertTrue(DatasetScanStatus.SUCCEEDED.isTerminal());
    }

    @Test
    void transitions() {
        assertEquals(DatasetScanStatus.RUNNING,
                machine.transition(DatasetScanStatus.PENDING, DatasetScanEvent.ACCEPT));
        assertEquals(DatasetScanStatus.SUCCEEDED,
                machine.transition(DatasetScanStatus.RUNNING, DatasetScanEvent.COMPLETE));
        assertEquals(DatasetScanStatus.FAILED,
                machine.transition(DatasetScanStatus.RUNNING, DatasetScanEvent.FAIL));
        assertEquals(DatasetScanStatus.PENDING,
                machine.transition(DatasetScanStatus.FAILED, DatasetScanEvent.RETRY));
        assertEquals(DatasetScanStatus.ABANDONED,
                machine.transition(DatasetScanStatus.FAILED, DatasetScanEvent.RETRY_EXHAUSTED));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(DatasetScanStatus.SUCCEEDED, DatasetScanEvent.FAIL));
    }
}
