package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.common.task.lifecycle.IllegalTransitionException;
import com.maas.common.task.lifecycle.TaskLifecycleNorms;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 基模收尾扫描任务状态机测试。 */
class AssetScanStateMachineTest {

    private final AssetScanStateMachine machine = AssetScanStateMachine.INSTANCE;

    @Test
    void conformsToNorms() {
        TaskLifecycleNorms.assertConforms(List.of(AssetScanStatus.values()));
        machine.validate();
        assertFalse(AssetScanStatus.FAILED.isTerminal());
        assertTrue(AssetScanStatus.FAILED.retriable());
        assertTrue(AssetScanStatus.SUCCEEDED.isTerminal());
    }

    @Test
    void transitions() {
        assertEquals(AssetScanStatus.RUNNING, machine.transition(AssetScanStatus.PENDING, AssetScanEvent.ACCEPT));
        assertEquals(AssetScanStatus.SUCCEEDED, machine.transition(AssetScanStatus.RUNNING, AssetScanEvent.COMPLETE));
        assertEquals(AssetScanStatus.FAILED, machine.transition(AssetScanStatus.RUNNING, AssetScanEvent.FAIL));
        assertEquals(AssetScanStatus.PENDING, machine.transition(AssetScanStatus.FAILED, AssetScanEvent.RETRY));
        assertEquals(AssetScanStatus.ABANDONED,
                machine.transition(AssetScanStatus.FAILED, AssetScanEvent.RETRY_EXHAUSTED));
        assertThrows(IllegalTransitionException.class,
                () -> machine.transition(AssetScanStatus.SUCCEEDED, AssetScanEvent.FAIL));
    }
}
