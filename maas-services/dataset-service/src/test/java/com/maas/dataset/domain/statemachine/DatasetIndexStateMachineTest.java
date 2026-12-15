/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import com.maas.dataset.domain.vo.DatasetIndexEvent;
import com.maas.dataset.domain.vo.DatasetIndexStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据集检索索引任务状态机测试。 */
class DatasetIndexStateMachineTest {

    private final DatasetIndexStateMachine machine = DatasetIndexStateMachine.INSTANCE;

    @Test
    void conformsAndTransitions() {
        TaskLifecycleNorms.assertConforms(List.of(DatasetIndexStatus.values()));
        machine.validate();
        assertTrue(DatasetIndexStatus.SUCCEEDED.isTerminal());
        assertEquals(DatasetIndexStatus.RUNNING,
                machine.transition(DatasetIndexStatus.PENDING, DatasetIndexEvent.ACCEPT));
        assertEquals(DatasetIndexStatus.SUCCEEDED,
                machine.transition(DatasetIndexStatus.RUNNING, DatasetIndexEvent.COMPLETE));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(DatasetIndexStatus.SUCCEEDED, DatasetIndexEvent.FAIL));
    }
}
