/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.statemachine;

import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.common.task.lifecycle.BaseTaskStateMachine;
import com.maas.common.task.lifecycle.Transition;

import java.util.Collection;
import java.util.List;

/** 基模拉取任务状态机（薄内核 + 领域转换表，对齐 ADR-0013）。 */
public final class ModelPullStateMachine extends BaseTaskStateMachine<PullStatus, PullEvent> {

    /** 单例（无状态）。 */
    public static final ModelPullStateMachine INSTANCE = new ModelPullStateMachine();

    private ModelPullStateMachine() {
        validate();
    }

    @Override
    protected Collection<PullStatus> states() {
        return List.of(PullStatus.values());
    }

    @Override
    protected List<Transition<PullStatus, PullEvent>> transitions() {
        return List.of(
                new Transition<>(PullStatus.PENDING, PullEvent.SUBMIT, PullStatus.PENDING),
                new Transition<>(PullStatus.PENDING, PullEvent.ACCEPT, PullStatus.RUNNING),
                new Transition<>(PullStatus.RUNNING, PullEvent.PROGRESS, PullStatus.RUNNING),
                new Transition<>(PullStatus.RUNNING, PullEvent.COMPLETE, PullStatus.SUCCEEDED),
                new Transition<>(PullStatus.RUNNING, PullEvent.FAIL, PullStatus.FAILED),
                new Transition<>(PullStatus.PENDING, PullEvent.FAIL, PullStatus.FAILED),
                new Transition<>(PullStatus.PENDING, PullEvent.PAUSE, PullStatus.PAUSED),
                new Transition<>(PullStatus.RUNNING, PullEvent.PAUSE, PullStatus.PAUSED),
                new Transition<>(PullStatus.PAUSED, PullEvent.RESUME, PullStatus.PENDING),
                new Transition<>(PullStatus.PENDING, PullEvent.CANCEL, PullStatus.CANCELLED),
                new Transition<>(PullStatus.RUNNING, PullEvent.CANCEL, PullStatus.CANCELLED),
                new Transition<>(PullStatus.PAUSED, PullEvent.CANCEL, PullStatus.CANCELLED),
                new Transition<>(PullStatus.FAILED, PullEvent.RETRY, PullStatus.PENDING),
                new Transition<>(PullStatus.FAILED, PullEvent.RETRY_EXHAUSTED, PullStatus.ABANDONED));
    }
}
