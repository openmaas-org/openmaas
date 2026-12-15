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

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 训练指标聚合：Prometheus 文本。 */
class TrainingPrometheusMetricsServiceTest {

    @Test
    void rendersStatusCounts() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        when(repo.findByStatus(any())).thenReturn(List.of());
        String out = new TrainingPrometheusMetricsService(repo).render();
        assertTrue(out.contains("maas_training_jobs{status=\"running\"} 0"));
        assertTrue(out.contains("maas_training_jobs{status=\"paused\"} 0"));
        assertTrue(out.contains("# TYPE maas_training_jobs gauge"));
    }

    @Test
    void sumsFailedRetries() {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingJob failed = new TrainingJob();
        failed.setRetryCount(2);
        when(repo.findByStatus(JobStatus.FAILED)).thenReturn(List.of(failed));
        String out = new TrainingPrometheusMetricsService(repo).render();
        assertTrue(out.contains("maas_training_jobs_retry_count 2"));
    }
}
