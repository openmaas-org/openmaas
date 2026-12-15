/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.job;

import com.maas.basemodel.app.support.ModelPullTransitionService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 看门狗按「无进展(updated_at)」判定，而非总时长（ADR-0013 §10）。
 */
class ModelPullWatchdogTest {

    @Test
    void failsRunningTaskStaleByUpdatedAt() {
        ModelPullTaskRepository repo = mock(ModelPullTaskRepository.class);
        ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);
        ModelPullTask task = new ModelPullTask();
        task.setId(99L);
        task.setStatus(PullStatus.RUNNING);
        when(repo.listRunningStaleBefore(any(), eq(200))).thenReturn(List.of(task));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        new ModelPullWatchdog(repo, transitions, 1_800_000L, true).scan();

        verify(transitions).transition(eq(99L), eq(PullEvent.FAIL), any(), eq("system"), eq("watchdog_timeout"));
        // 不再按 started_at 总时长查询（避免长任务误杀）
        verify(repo, never()).listRunningStartedBefore(any(), anyInt());
    }

    @Test
    void disabledWatchdogDoesNothing() {
        ModelPullTaskRepository repo = mock(ModelPullTaskRepository.class);
        ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);

        new ModelPullWatchdog(repo, transitions, 1_800_000L, false).scan();

        verifyNoInteractions(repo, transitions);
    }
}
