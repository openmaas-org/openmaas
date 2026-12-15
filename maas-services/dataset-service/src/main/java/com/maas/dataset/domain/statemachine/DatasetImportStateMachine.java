package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;

import java.util.Collection;
import java.util.List;

/** 数据集导入任务状态机（薄内核 + 领域转换表）。 */
public final class DatasetImportStateMachine extends BaseTaskStateMachine<ImportStatus, ImportEvent> {

    /** 单例（无状态）。 */
    public static final DatasetImportStateMachine INSTANCE = new DatasetImportStateMachine();

    private DatasetImportStateMachine() {
        validate();
    }

    @Override
    protected Collection<ImportStatus> states() {
        return List.of(ImportStatus.values());
    }

    @Override
    protected List<Transition<ImportStatus, ImportEvent>> transitions() {
        return List.of(
                new Transition<>(ImportStatus.PENDING, ImportEvent.SUBMIT, ImportStatus.PENDING),
                new Transition<>(ImportStatus.PENDING, ImportEvent.ACCEPT, ImportStatus.RUNNING),
                new Transition<>(ImportStatus.RUNNING, ImportEvent.PROGRESS, ImportStatus.RUNNING),
                new Transition<>(ImportStatus.RUNNING, ImportEvent.PAUSE, ImportStatus.PAUSED),
                new Transition<>(ImportStatus.PENDING, ImportEvent.PAUSE, ImportStatus.PAUSED),
                new Transition<>(ImportStatus.PAUSED, ImportEvent.RESUME, ImportStatus.PENDING),
                new Transition<>(ImportStatus.PAUSED, ImportEvent.CANCEL, ImportStatus.CANCELLED),
                new Transition<>(ImportStatus.RUNNING, ImportEvent.COMPLETE, ImportStatus.SUCCEEDED),
                new Transition<>(ImportStatus.RUNNING, ImportEvent.FAIL, ImportStatus.FAILED),
                new Transition<>(ImportStatus.PENDING, ImportEvent.FAIL, ImportStatus.FAILED),
                new Transition<>(ImportStatus.PENDING, ImportEvent.CANCEL, ImportStatus.CANCELLED),
                new Transition<>(ImportStatus.RUNNING, ImportEvent.CANCEL, ImportStatus.CANCELLED),
                new Transition<>(ImportStatus.FAILED, ImportEvent.RETRY, ImportStatus.PENDING),
                new Transition<>(ImportStatus.FAILED, ImportEvent.RETRY_EXHAUSTED, ImportStatus.ABANDONED));
    }
}
