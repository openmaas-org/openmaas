/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.maas.basemodel.app.service.ModelAssetScanService;
import com.maas.basemodel.app.service.ModelMetadataExtractor;
import com.maas.basemodel.app.support.ModelPullTransitionService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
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
 * TASK_RESULT 语义：后台不产生 CANCELLED（ADR-0013 §10）。
 *
 * <p>非用户取消的运行时 cancelled 上报 → FAILED；用户取消/暂停的迟到/诱因 cancelled → 忽略。</p>
 */
class TaskResultHandlerTest {

    private TaskResultHandler handler(ModelPullTaskRepository repo, ModelPullTransitionService transitions) {
        return new TaskResultHandler(repo, mock(BaseModelRepository.class),
                mock(ModelMetadataExtractor.class), transitions, mock(ModelAssetScanService.class));
    }

    private static WsPayloads.TaskResult result(String status) {
        return new WsPayloads.TaskResult(status, null, null, null, null, null, null);
    }

    @Test
    void runtimeCancelledOnRunningTaskBecomesFailedNotCancelled() {
        ModelPullTaskRepository repo = mock(ModelPullTaskRepository.class);
        ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);
        ModelPullTask task = new ModelPullTask();
        task.setId(99L);
        task.setStatus(PullStatus.RUNNING);
        when(repo.findById(99L)).thenReturn(Optional.of(task));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        handler(repo, transitions).handle("99", result("cancelled"));

        verify(transitions).transition(eq(99L), eq(PullEvent.FAIL), any(), eq("system"), any());
        verify(transitions, never()).transition(anyLong(), eq(PullEvent.CANCEL), any(), anyString(), any());
    }

    @Test
    void cancelledReportForAlreadyCancelledTaskIsIgnored() {
        ModelPullTaskRepository repo = mock(ModelPullTaskRepository.class);
        ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);
        ModelPullTask task = new ModelPullTask();
        task.setId(99L);
        task.setStatus(PullStatus.CANCELLED);
        when(repo.findById(99L)).thenReturn(Optional.of(task));

        handler(repo, transitions).handle("99", result("cancelled"));

        verifyNoInteractions(transitions);
    }

    @Test
    void cancelledReportForPausedTaskIsIgnored() {
        ModelPullTaskRepository repo = mock(ModelPullTaskRepository.class);
        ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);
        ModelPullTask task = new ModelPullTask();
        task.setId(99L);
        task.setStatus(PullStatus.PAUSED);
        when(repo.findById(99L)).thenReturn(Optional.of(task));

        handler(repo, transitions).handle("99", result("cancelled"));

        verifyNoInteractions(transitions);
    }
}
