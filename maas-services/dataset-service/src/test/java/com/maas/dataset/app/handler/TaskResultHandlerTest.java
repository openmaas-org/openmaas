/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.dataset.app.service.DatasetScanService;
import com.maas.dataset.app.support.DatasetImportTransitionService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
import com.maas.common.runtime.ws.WsPayloads;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 数据集导入 TASK_RESULT 语义：后台不产生 CANCELLED（ADR-0013 §10）。
 */
class TaskResultHandlerTest {

    private TaskResultHandler handler(DatasetImportTaskRepository repo, DatasetImportTransitionService transitions) {
        return new TaskResultHandler(repo, mock(DatasetRepository.class), transitions,
                mock(DatasetScanService.class), new ObjectMapper());
    }

    private static WsPayloads.TaskResult result(String status) {
        return new WsPayloads.TaskResult(status, null, null, null, null, null, null);
    }

    @Test
    void runtimeCancelledOnRunningTaskBecomesFailedNotCancelled() {
        DatasetImportTaskRepository repo = mock(DatasetImportTaskRepository.class);
        DatasetImportTransitionService transitions = mock(DatasetImportTransitionService.class);
        DatasetImportTask task = new DatasetImportTask();
        task.setId(99L);
        task.setStatus(ImportStatus.RUNNING);
        when(repo.findById(99L)).thenReturn(Optional.of(task));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        handler(repo, transitions).handle("99", result("cancelled"));

        verify(transitions).transition(eq(99L), eq(ImportEvent.FAIL), any(), eq("system"), any());
        verify(transitions, never()).transition(anyLong(), eq(ImportEvent.CANCEL), any(), anyString(), any());
    }

    @Test
    void cancelledReportForAlreadyCancelledTaskIsIgnored() {
        DatasetImportTaskRepository repo = mock(DatasetImportTaskRepository.class);
        DatasetImportTransitionService transitions = mock(DatasetImportTransitionService.class);
        DatasetImportTask task = new DatasetImportTask();
        task.setId(99L);
        task.setStatus(ImportStatus.CANCELLED);
        when(repo.findById(99L)).thenReturn(Optional.of(task));

        handler(repo, transitions).handle("99", result("cancelled"));

        verifyNoInteractions(transitions);
    }

    @Test
    void cancelledReportForPausedTaskIsIgnored() {
        DatasetImportTaskRepository repo = mock(DatasetImportTaskRepository.class);
        DatasetImportTransitionService transitions = mock(DatasetImportTransitionService.class);
        DatasetImportTask task = new DatasetImportTask();
        task.setId(99L);
        task.setStatus(ImportStatus.PAUSED);
        when(repo.findById(99L)).thenReturn(Optional.of(task));

        handler(repo, transitions).handle("99", result("cancelled"));

        verifyNoInteractions(transitions);
    }
}
