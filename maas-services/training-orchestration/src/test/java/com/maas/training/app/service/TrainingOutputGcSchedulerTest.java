/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 失败/取消 partial 输出 GC。 */
class TrainingOutputGcSchedulerTest {

    private TrainingJob job(JobStatus status, Long artifactId, OffsetDateTime finished) {
        TrainingJob j = new TrainingJob();
        j.setId(1L);
        j.setTenantId(0L);
        j.setName("job-a");
        j.setOutputName("out-a");
        j.setStatus(status);
        j.setOutputArtifactId(artifactId);
        j.setFinishedAt(finished);
        return j;
    }

    @Test
    void purgesFailedPartialOutput() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        TrainingJob j = job(JobStatus.FAILED, null, OffsetDateTime.now().minusDays(10));
        when(repo.findByStatus(JobStatus.FAILED)).thenReturn(List.of(j));
        when(repo.findByStatus(JobStatus.CANCELLED)).thenReturn(List.of());
        when(repo.findByStatus(JobStatus.ABANDONED)).thenReturn(List.of());
        when(minio.listObjects(anyString(), eq("training/tenant-0/out-a/")))
                .thenReturn(List.of(new MinioTemplate.ObjectEntry("out-a/a.bin", "training/tenant-0/out-a/a.bin", 1)));

        new TrainingOutputGcScheduler(repo, minio, "maas-artifacts", "training", true, 7).gc();

        verify(minio, times(1)).remove("maas-artifacts", "training/tenant-0/out-a/a.bin");
    }

    @Test
    void skipsRegisteredArtifactAndRecent() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        TrainingJob registered = job(JobStatus.FAILED, 99L, OffsetDateTime.now().minusDays(30));
        TrainingJob recent = job(JobStatus.CANCELLED, null, OffsetDateTime.now().minusDays(1));
        when(repo.findByStatus(JobStatus.FAILED)).thenReturn(List.of(registered));
        when(repo.findByStatus(JobStatus.CANCELLED)).thenReturn(List.of(recent));
        when(repo.findByStatus(JobStatus.ABANDONED)).thenReturn(List.of());

        new TrainingOutputGcScheduler(repo, minio, "maas-artifacts", "training", true, 7).gc();

        verify(minio, never()).remove(anyString(), anyString());
    }
}
