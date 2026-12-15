package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;

import java.util.Collection;
import java.util.List;

/** 基模收尾扫描任务状态机（薄内核 + 领域转换表）。 */
public final class AssetScanStateMachine extends BaseTaskStateMachine<AssetScanStatus, AssetScanEvent> {

    /** 单例（无状态）。 */
    public static final AssetScanStateMachine INSTANCE = new AssetScanStateMachine();

    private AssetScanStateMachine() {
        validate();
    }

    @Override
    protected Collection<AssetScanStatus> states() {
        return List.of(AssetScanStatus.values());
    }

    @Override
    protected List<Transition<AssetScanStatus, AssetScanEvent>> transitions() {
        return List.of(
                new Transition<>(AssetScanStatus.PENDING, AssetScanEvent.SUBMIT, AssetScanStatus.PENDING),
                new Transition<>(AssetScanStatus.PENDING, AssetScanEvent.ACCEPT, AssetScanStatus.RUNNING),
                new Transition<>(AssetScanStatus.RUNNING, AssetScanEvent.PROGRESS, AssetScanStatus.RUNNING),
                new Transition<>(AssetScanStatus.RUNNING, AssetScanEvent.COMPLETE, AssetScanStatus.SUCCEEDED),
                new Transition<>(AssetScanStatus.RUNNING, AssetScanEvent.FAIL, AssetScanStatus.FAILED),
                new Transition<>(AssetScanStatus.PENDING, AssetScanEvent.FAIL, AssetScanStatus.FAILED),
                new Transition<>(AssetScanStatus.PENDING, AssetScanEvent.CANCEL, AssetScanStatus.CANCELLED),
                new Transition<>(AssetScanStatus.RUNNING, AssetScanEvent.CANCEL, AssetScanStatus.CANCELLED),
                new Transition<>(AssetScanStatus.FAILED, AssetScanEvent.RETRY, AssetScanStatus.PENDING),
                new Transition<>(AssetScanStatus.FAILED, AssetScanEvent.RETRY_EXHAUSTED, AssetScanStatus.ABANDONED));
    }
}
