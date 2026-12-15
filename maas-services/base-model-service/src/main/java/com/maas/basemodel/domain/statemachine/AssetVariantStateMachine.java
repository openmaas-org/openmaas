package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.AssetVariantEvent;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;

import java.util.Collection;
import java.util.List;

/** 基模变体资产状态机（Phase 0 骨架；Phase 1 运行时接入后驱动）。 */
public final class AssetVariantStateMachine extends BaseTaskStateMachine<AssetVariantStatus, AssetVariantEvent> {

    /** 单例（无状态）。 */
    public static final AssetVariantStateMachine INSTANCE = new AssetVariantStateMachine();

    private AssetVariantStateMachine() {
        validate();
    }

    @Override
    protected Collection<AssetVariantStatus> states() {
        return List.of(AssetVariantStatus.values());
    }

    @Override
    protected List<Transition<AssetVariantStatus, AssetVariantEvent>> transitions() {
        return List.of(
                new Transition<>(AssetVariantStatus.PULLED, AssetVariantEvent.VERIFY, AssetVariantStatus.VERIFYING),
                new Transition<>(AssetVariantStatus.VERIFYING, AssetVariantEvent.VERIFIED, AssetVariantStatus.SCANNING),
                new Transition<>(AssetVariantStatus.SCANNING, AssetVariantEvent.SCANNED, AssetVariantStatus.METADATA_EXTRACTING),
                new Transition<>(AssetVariantStatus.METADATA_EXTRACTING, AssetVariantEvent.METADATA_DONE, AssetVariantStatus.COMPLIANCE_CHECKING),
                new Transition<>(AssetVariantStatus.COMPLIANCE_CHECKING, AssetVariantEvent.COMPLIANT, AssetVariantStatus.READY),
                new Transition<>(AssetVariantStatus.COMPLIANCE_CHECKING, AssetVariantEvent.WARN, AssetVariantStatus.WARN),
                new Transition<>(AssetVariantStatus.COMPLIANCE_CHECKING, AssetVariantEvent.BLOCK, AssetVariantStatus.BLOCKED),
                new Transition<>(AssetVariantStatus.VERIFYING, AssetVariantEvent.FAIL, AssetVariantStatus.FAILED),
                new Transition<>(AssetVariantStatus.SCANNING, AssetVariantEvent.FAIL, AssetVariantStatus.FAILED),
                new Transition<>(AssetVariantStatus.METADATA_EXTRACTING, AssetVariantEvent.FAIL, AssetVariantStatus.FAILED),
                new Transition<>(AssetVariantStatus.COMPLIANCE_CHECKING, AssetVariantEvent.FAIL, AssetVariantStatus.FAILED),
                new Transition<>(AssetVariantStatus.FAILED, AssetVariantEvent.RETRY, AssetVariantStatus.PULLED),
                new Transition<>(AssetVariantStatus.SCANNING, AssetVariantEvent.QUARANTINE, AssetVariantStatus.QUARANTINED),
                new Transition<>(AssetVariantStatus.QUARANTINED, AssetVariantEvent.RESCAN, AssetVariantStatus.SCANNING),
                new Transition<>(AssetVariantStatus.BLOCKED, AssetVariantEvent.ABANDON, AssetVariantStatus.ABANDONED),
                new Transition<>(AssetVariantStatus.QUARANTINED, AssetVariantEvent.ABANDON, AssetVariantStatus.ABANDONED));
    }
}
