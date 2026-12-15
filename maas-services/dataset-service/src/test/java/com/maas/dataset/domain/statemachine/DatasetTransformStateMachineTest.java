/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import com.maas.dataset.domain.vo.DatasetTransformEvent;
import com.maas.dataset.domain.vo.DatasetTransformStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据集派生处理任务状态机测试。 */
class DatasetTransformStateMachineTest {

    private final DatasetTransformStateMachine machine = DatasetTransformStateMachine.INSTANCE;

    @Test
    void conformsAndTransitions() {
        TaskLifecycleNorms.assertConforms(List.of(DatasetTransformStatus.values()));
        machine.validate();
        assertTrue(DatasetTransformStatus.SUCCEEDED.isTerminal());
        assertEquals(DatasetTransformStatus.RUNNING,
                machine.transition(DatasetTransformStatus.PENDING, DatasetTransformEvent.ACCEPT));
        assertEquals(DatasetTransformStatus.SUCCEEDED,
                machine.transition(DatasetTransformStatus.RUNNING, DatasetTransformEvent.COMPLETE));
        assertEquals(DatasetTransformStatus.FAILED,
                machine.transition(DatasetTransformStatus.RUNNING, DatasetTransformEvent.FAIL));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(DatasetTransformStatus.SUCCEEDED, DatasetTransformEvent.FAIL));
    }
}
