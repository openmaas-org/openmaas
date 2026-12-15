/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.app.support.HeartbeatPolicy;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 静默超时扫描：首次补种与超时置失败。 */
class TrainingHeartbeatSchedulerTest {

    private HeartbeatPolicy policy() {
        HeartbeatPolicy p = new HeartbeatPolicy();
        p.setDefaultSeconds(900);
        return p;
    }

    @Test
    void seedsDeadlineWhenMissing() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of(job));
        new TrainingHeartbeatScheduler(repo, policy()).scan();
        assertNotNull(job.getHeartbeatDeadline());
        assertEquals(JobStatus.RUNNING, job.getStatus());
    }

    @Test
    void seedsWithJobOverride() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        job.setHeartbeatSeconds(120);
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of(job));
        new TrainingHeartbeatScheduler(repo, policy()).scan();
        assertNotNull(job.getHeartbeatDeadline());
        assertTrue(job.getHeartbeatDeadline().isAfter(OffsetDateTime.now().plusSeconds(100)));
        assertTrue(job.getHeartbeatDeadline().isBefore(OffsetDateTime.now().plusSeconds(140)));
    }

    @Test
    void marksFailedWhenPastDeadline() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob job = new TrainingJob();
        job.setStatus(JobStatus.RUNNING);
        job.setHeartbeatDeadline(OffsetDateTime.now().minusMinutes(5));
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of(job));
        new TrainingHeartbeatScheduler(repo, policy()).scan();
        assertEquals(JobStatus.FAILED, job.getStatus());
        assertTrue(job.getErrorMessage().contains("heartbeat_timeout"));
    }
}
