/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.statemachine;

import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;
import com.maas.dataset.domain.vo.DatasetIndexEvent;
import com.maas.dataset.domain.vo.DatasetIndexStatus;

import java.util.Collection;
import java.util.List;

/** 数据集检索索引任务状态机。 */
public final class DatasetIndexStateMachine
        extends BaseTaskStateMachine<DatasetIndexStatus, DatasetIndexEvent> {

    public static final DatasetIndexStateMachine INSTANCE = new DatasetIndexStateMachine();

    private DatasetIndexStateMachine() { validate(); }

    @Override protected Collection<DatasetIndexStatus> states() {
        return List.of(DatasetIndexStatus.values());
    }

    @Override protected List<Transition<DatasetIndexStatus, DatasetIndexEvent>> transitions() {
        return List.of(
                new Transition<>(DatasetIndexStatus.PENDING, DatasetIndexEvent.SUBMIT, DatasetIndexStatus.PENDING),
                new Transition<>(DatasetIndexStatus.PENDING, DatasetIndexEvent.ACCEPT, DatasetIndexStatus.RUNNING),
                new Transition<>(DatasetIndexStatus.RUNNING, DatasetIndexEvent.PROGRESS, DatasetIndexStatus.RUNNING),
                new Transition<>(DatasetIndexStatus.RUNNING, DatasetIndexEvent.COMPLETE, DatasetIndexStatus.SUCCEEDED),
                new Transition<>(DatasetIndexStatus.RUNNING, DatasetIndexEvent.FAIL, DatasetIndexStatus.FAILED),
                new Transition<>(DatasetIndexStatus.PENDING, DatasetIndexEvent.FAIL, DatasetIndexStatus.FAILED),
                new Transition<>(DatasetIndexStatus.PENDING, DatasetIndexEvent.CANCEL, DatasetIndexStatus.CANCELLED),
                new Transition<>(DatasetIndexStatus.RUNNING, DatasetIndexEvent.CANCEL, DatasetIndexStatus.CANCELLED),
                new Transition<>(DatasetIndexStatus.FAILED, DatasetIndexEvent.RETRY, DatasetIndexStatus.PENDING),
                new Transition<>(DatasetIndexStatus.FAILED, DatasetIndexEvent.RETRY_EXHAUSTED, DatasetIndexStatus.ABANDONED));
    }
}
