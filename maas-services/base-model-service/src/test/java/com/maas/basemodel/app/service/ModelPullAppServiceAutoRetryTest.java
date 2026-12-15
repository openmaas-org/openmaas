/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.support.ModelPullTransitionService;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.port.RuntimeCommandPort;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullEvent;
import com.maas.basemodel.domain.vo.PullStatus;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 自动重试与同基模活动任务冲突时的保护逻辑。 */
class ModelPullAppServiceAutoRetryTest {

    private final BaseModelRepository baseModelRepository = mock(BaseModelRepository.class);
    private final ModelPullTaskRepository pullTaskRepository = mock(ModelPullTaskRepository.class);
    private final ModelPullTransitionService transitions = mock(ModelPullTransitionService.class);
    private final RuntimeCommandPort runtimeCommandPort = mock(RuntimeCommandPort.class);
    private final ModelPullAppService service = new ModelPullAppService(
            baseModelRepository, pullTaskRepository, transitions, runtimeCommandPort,
            new ObjectMapper(), 86_400, "hf-token", "maas-models", "base-models");

    @Test
    void skipsAutoRetryWhenAnotherActiveTaskExists() {
        ModelPullTask failed = task(1L, 10L, PullStatus.FAILED);
        ModelPullTask pending = task(2L, 10L, PullStatus.PENDING);
        when(pullTaskRepository.findById(1L)).thenReturn(Optional.of(failed));
        when(pullTaskRepository.findActiveByBaseModelId(10L)).thenReturn(Optional.of(pending));

        service.retryFailed(1L);

        verify(transitions).transition(eq(1L), eq(PullEvent.RETRY_EXHAUSTED),
                argThat(sets -> String.valueOf(sets.get("error_message"))
                        .contains("superseded by active pull task 2")),
                eq("system"), eq("auto_retry_superseded"));
        verify(transitions, never()).transition(eq(1L), eq(PullEvent.RETRY),
                any(), anyString(), anyString());
    }

    @Test
    void retriesFailedWhenNoActiveTaskExists() {
        ModelPullTask failed = task(1L, 10L, PullStatus.FAILED);
        when(pullTaskRepository.findById(1L)).thenReturn(Optional.of(failed));
        when(pullTaskRepository.findActiveByBaseModelId(10L)).thenReturn(Optional.empty());
        when(transitions.transition(eq(1L), eq(PullEvent.RETRY), any(), eq("system"), eq("auto_retry")))
                .thenReturn(failed);
        when(baseModelRepository.findById(10L)).thenReturn(Optional.empty());

        service.retryFailed(1L);

        verify(transitions).transition(eq(1L), eq(PullEvent.RETRY), any(), eq("system"), eq("auto_retry"));
    }

    private static ModelPullTask task(Long id, Long baseModelId, PullStatus status) {
        ModelPullTask task = new ModelPullTask();
        task.setId(id);
        task.setBaseModelId(baseModelId);
        task.setStatus(status);
        return task;
    }
}
