/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.job;

import com.maas.dataset.app.support.DatasetImportTransitionService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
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
 * 导入看门狗按「无进展(updated_at)」判定，而非总时长（ADR-0013 §10）。
 */
class DatasetImportWatchdogTest {

    @Test
    void failsRunningTaskStaleByUpdatedAt() {
        DatasetImportTaskRepository repo = mock(DatasetImportTaskRepository.class);
        DatasetImportTransitionService transitions = mock(DatasetImportTransitionService.class);
        DatasetImportTask task = new DatasetImportTask();
        task.setId(99L);
        task.setStatus(ImportStatus.RUNNING);
        when(repo.listRunningStaleBefore(any(), eq(200))).thenReturn(List.of(task));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        new DatasetImportWatchdog(repo, transitions, 1_800_000L, true).scan();

        verify(transitions).transition(eq(99L), eq(ImportEvent.FAIL), any(), eq("system"), eq("watchdog_timeout"));
        verify(repo, never()).listRunningStartedBefore(any(), anyInt());
    }

    @Test
    void disabledWatchdogDoesNothing() {
        DatasetImportTaskRepository repo = mock(DatasetImportTaskRepository.class);
        DatasetImportTransitionService transitions = mock(DatasetImportTransitionService.class);

        new DatasetImportWatchdog(repo, transitions, 1_800_000L, false).scan();

        verifyNoInteractions(repo, transitions);
    }
}
