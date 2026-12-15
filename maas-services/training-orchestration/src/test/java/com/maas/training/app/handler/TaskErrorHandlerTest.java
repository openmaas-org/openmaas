/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.maas.common.runtime.ws.WsErrorCode;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TASK_ERROR 处理：非可重试码应停用自动重试。 */
class TaskErrorHandlerTest {

    private TrainingJob job(boolean autoRetry) {
        TrainingJob job = new TrainingJob();
        job.setId(1L);
        job.setStatus(JobStatus.RUNNING);
        job.setAutoRetry(autoRetry);
        return job;
    }

    @Test
    void nonRetryableCodeDisablesAutoRetry() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = job(true);
        when(repo.findById(1L)).thenReturn(Optional.of(job));

        new TaskErrorHandler(repo).handle("1",
                new WsPayloads.TaskError(WsErrorCode.TRAINING_ENV_UNSUPPORTED, "env", null, false));

        assertFalse(job.getAutoRetry());
        verify(repo).update(job);
    }

    @Test
    void pausedJobIgnoresError() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = job(true);
        job.setStatus(JobStatus.PAUSED);
        when(repo.findById(1L)).thenReturn(Optional.of(job));

        new TaskErrorHandler(repo).handle("1",
                new WsPayloads.TaskError(WsErrorCode.TRAINING_FAILED, "killed", null, true));

        assertEquals(JobStatus.PAUSED, job.getStatus());
        verify(repo, never()).update(job);
    }

    @Test
    void retryableCodeKeepsAutoRetry() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = job(true);
        when(repo.findById(1L)).thenReturn(Optional.of(job));

        new TaskErrorHandler(repo).handle("1",
                new WsPayloads.TaskError(WsErrorCode.GPU_OOM, "oom", null, true));

        assertTrue(job.getAutoRetry());
        verify(repo).update(job);
    }
}
