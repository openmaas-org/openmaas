/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import com.maas.dataset.domain.vo.DatasetScanStatus;

import java.util.Collection;
import java.util.List;

/** 数据集收尾扫描任务状态机（薄内核 + 领域转换表）。 */
public final class DatasetScanStateMachine
        extends BaseTaskStateMachine<DatasetScanStatus, DatasetScanEvent> {

    /** 单例（无状态）。 */
    public static final DatasetScanStateMachine INSTANCE = new DatasetScanStateMachine();

    private DatasetScanStateMachine() {
        validate();
    }

    @Override
    protected Collection<DatasetScanStatus> states() {
        return List.of(DatasetScanStatus.values());
    }

    @Override
    protected List<Transition<DatasetScanStatus, DatasetScanEvent>> transitions() {
        return List.of(
                new Transition<>(DatasetScanStatus.PENDING, DatasetScanEvent.SUBMIT, DatasetScanStatus.PENDING),
                new Transition<>(DatasetScanStatus.PENDING, DatasetScanEvent.ACCEPT, DatasetScanStatus.RUNNING),
                new Transition<>(DatasetScanStatus.RUNNING, DatasetScanEvent.PROGRESS, DatasetScanStatus.RUNNING),
                new Transition<>(DatasetScanStatus.RUNNING, DatasetScanEvent.COMPLETE, DatasetScanStatus.SUCCEEDED),
                new Transition<>(DatasetScanStatus.RUNNING, DatasetScanEvent.FAIL, DatasetScanStatus.FAILED),
                new Transition<>(DatasetScanStatus.PENDING, DatasetScanEvent.FAIL, DatasetScanStatus.FAILED),
                new Transition<>(DatasetScanStatus.PENDING, DatasetScanEvent.CANCEL, DatasetScanStatus.CANCELLED),
                new Transition<>(DatasetScanStatus.RUNNING, DatasetScanEvent.CANCEL, DatasetScanStatus.CANCELLED),
                new Transition<>(DatasetScanStatus.FAILED, DatasetScanEvent.RETRY, DatasetScanStatus.PENDING),
                new Transition<>(DatasetScanStatus.FAILED, DatasetScanEvent.RETRY_EXHAUSTED, DatasetScanStatus.ABANDONED));
    }
}
