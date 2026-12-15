/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;
import com.maas.dataset.domain.vo.DatasetTransformEvent;
import com.maas.dataset.domain.vo.DatasetTransformStatus;

import java.util.Collection;
import java.util.List;

/** 数据集派生处理任务状态机。 */
public final class DatasetTransformStateMachine
        extends BaseTaskStateMachine<DatasetTransformStatus, DatasetTransformEvent> {

    /** 单例（无状态）。 */
    public static final DatasetTransformStateMachine INSTANCE = new DatasetTransformStateMachine();

    private DatasetTransformStateMachine() {
        validate();
    }

    @Override
    protected Collection<DatasetTransformStatus> states() {
        return List.of(DatasetTransformStatus.values());
    }

    @Override
    protected List<Transition<DatasetTransformStatus, DatasetTransformEvent>> transitions() {
        return List.of(
                new Transition<>(DatasetTransformStatus.PENDING, DatasetTransformEvent.SUBMIT, DatasetTransformStatus.PENDING),
                new Transition<>(DatasetTransformStatus.PENDING, DatasetTransformEvent.ACCEPT, DatasetTransformStatus.RUNNING),
                new Transition<>(DatasetTransformStatus.RUNNING, DatasetTransformEvent.PROGRESS, DatasetTransformStatus.RUNNING),
                new Transition<>(DatasetTransformStatus.RUNNING, DatasetTransformEvent.COMPLETE, DatasetTransformStatus.SUCCEEDED),
                new Transition<>(DatasetTransformStatus.RUNNING, DatasetTransformEvent.FAIL, DatasetTransformStatus.FAILED),
                new Transition<>(DatasetTransformStatus.PENDING, DatasetTransformEvent.FAIL, DatasetTransformStatus.FAILED),
                new Transition<>(DatasetTransformStatus.PENDING, DatasetTransformEvent.CANCEL, DatasetTransformStatus.CANCELLED),
                new Transition<>(DatasetTransformStatus.RUNNING, DatasetTransformEvent.CANCEL, DatasetTransformStatus.CANCELLED),
                new Transition<>(DatasetTransformStatus.FAILED, DatasetTransformEvent.RETRY, DatasetTransformStatus.PENDING),
                new Transition<>(DatasetTransformStatus.FAILED, DatasetTransformEvent.RETRY_EXHAUSTED, DatasetTransformStatus.ABANDONED));
    }
}
