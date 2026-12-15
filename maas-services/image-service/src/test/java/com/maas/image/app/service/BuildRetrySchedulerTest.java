/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 重试调度：未耗尽 RETRY，耗尽 RETRY_EXHAUSTED（ADR-0012 F5）。 */
class BuildRetrySchedulerTest {

    @Test
    void retryAndExhaust() {
        BuildTaskRepository repo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskTransitionService fsm = Mockito.mock(BuildTaskTransitionService.class);

        BuildTask due = new BuildTask();
        due.setId(1L);
        due.setStatus(BuildStatus.FAILED);
        due.setRetryCount(1);
        due.setMaxRetries(3);

        BuildTask exhausted = new BuildTask();
        exhausted.setId(2L);
        exhausted.setStatus(BuildStatus.FAILED);
        exhausted.setRetryCount(3);
        exhausted.setMaxRetries(3);

        when(repo.listDueRetry(any(), eq(200))).thenReturn(List.of(due, exhausted));
        when(fsm.transition(eq(1L), eq(BuildEvent.RETRY), any(), any())).thenReturn(due);

        new BuildRetryScheduler(repo, fsm, Mockito.mock(ImageMetricsService.class)).scan();

        verify(fsm).transition(eq(1L), eq(BuildEvent.RETRY), any(), any());
        verify(repo).clearRetryState(eq(1L), eq(2));
        verify(fsm).transition(eq(2L), eq(BuildEvent.RETRY_EXHAUSTED), any(), any());
        verify(fsm, never()).transition(eq(2L), eq(BuildEvent.RETRY), any(), any());
    }
}
