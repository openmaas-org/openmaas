package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据集导入状态机：规范对齐与转换。 */
class DatasetImportStateMachineTest {

    private final DatasetImportStateMachine machine = DatasetImportStateMachine.INSTANCE;

    @Test
    void conformsToNorms() {
        TaskLifecycleNorms.assertConforms(List.of(ImportStatus.values()));
        machine.validate();
        assertFalse(ImportStatus.FAILED.isTerminal());
        assertTrue(ImportStatus.FAILED.retriable());
        assertTrue(ImportStatus.ABANDONED.isTerminal());
    }

    @Test
    void transitions() {
        assertEquals(ImportStatus.RUNNING, machine.transition(ImportStatus.PENDING, ImportEvent.ACCEPT));
        assertEquals(ImportStatus.PAUSED, machine.transition(ImportStatus.RUNNING, ImportEvent.PAUSE));
        assertEquals(ImportStatus.PENDING, machine.transition(ImportStatus.PAUSED, ImportEvent.RESUME));
        assertEquals(ImportStatus.CANCELLED, machine.transition(ImportStatus.PAUSED, ImportEvent.CANCEL));
        assertEquals(ImportStatus.SUCCEEDED, machine.transition(ImportStatus.RUNNING, ImportEvent.COMPLETE));
        assertEquals(ImportStatus.FAILED, machine.transition(ImportStatus.RUNNING, ImportEvent.FAIL));
        assertEquals(ImportStatus.PENDING, machine.transition(ImportStatus.FAILED, ImportEvent.RETRY));
        assertEquals(ImportStatus.ABANDONED, machine.transition(ImportStatus.FAILED, ImportEvent.RETRY_EXHAUSTED));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(ImportStatus.SUCCEEDED, ImportEvent.FAIL));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(ImportStatus.PENDING, ImportEvent.COMPLETE));
    }

    @Test
    void terminalStatesAreNotRecoverable() {
        // 终态不可同任务回溯（ADR-0013 内核不变量）：取消/放弃不得 RETRY
        assertFalse(ImportStatus.CANCELLED.retriable());
        assertFalse(ImportStatus.ABANDONED.retriable());
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(ImportStatus.CANCELLED, ImportEvent.RETRY));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(ImportStatus.ABANDONED, ImportEvent.RETRY));
    }
}
