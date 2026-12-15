/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** stale queued/paused 自动取消。 */
class TrainingStaleJobSchedulerTest {

    @Test
    void cancelsStaleQueuedAndPausedJobs() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        TrainingJobCommandService command = Mockito.mock(TrainingJobCommandService.class);
        TrainingStaleJobScheduler scheduler = new TrainingStaleJobScheduler(repo, command, true, 24, 24);

        TrainingJob queued = new TrainingJob();
        queued.setId(501L);
        queued.setStatus(JobStatus.QUEUED);
        queued.setUpdatedAt(OffsetDateTime.now().minusHours(48));
        TrainingJob paused = new TrainingJob();
        paused.setId(502L);
        paused.setStatus(JobStatus.PAUSED);
        paused.setUpdatedAt(OffsetDateTime.now().minusHours(48));

        when(repo.findByStatus(JobStatus.QUEUED)).thenReturn(List.of(queued));
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of(paused));

        scheduler.scan();

        verify(command).cancel(501L);
        verify(command).cancel(502L);
    }

    @Test
    void keepsFreshJobs() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        TrainingJobCommandService command = Mockito.mock(TrainingJobCommandService.class);
        TrainingStaleJobScheduler scheduler = new TrainingStaleJobScheduler(repo, command, true, 24, 24);

        TrainingJob fresh = new TrainingJob();
        fresh.setId(503L);
        fresh.setStatus(JobStatus.QUEUED);
        fresh.setUpdatedAt(OffsetDateTime.now().minusHours(1));
        when(repo.findByStatus(JobStatus.QUEUED)).thenReturn(List.of(fresh));
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of());

        scheduler.scan();

        verify(command, Mockito.never()).cancel(503L);
    }
}
