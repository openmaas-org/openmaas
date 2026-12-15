/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.maas.common.redis.event.DomainEventPublisher;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** 训练事件发布：显式使用任务租户，供 SSE 过滤命中。 */
class TrainingJobEventPublisherTest {

    @Test
    void publishesRuntimeWithJobTenant() {
        DomainEventPublisher delegate = mock(DomainEventPublisher.class);
        TrainingJobEventPublisher publisher = new TrainingJobEventPublisher(delegate);
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("loss", 0.5);
        TrainingRuntimeStore.MetricPoint point = new TrainingRuntimeStore.MetricPoint(
                10L, 1.0, 0.5, 0.0002, 1.1);

        publisher.publishRuntime("7", 42L, "train", 25, 10L, 100L, metrics, point);

        verify(delegate).publish(eq("training-runtime"), eq(42L), anyMap());
    }

    @Test
    void publishesLogWithJobTenant() {
        DomainEventPublisher delegate = mock(DomainEventPublisher.class);
        TrainingJobEventPublisher publisher = new TrainingJobEventPublisher(delegate);

        publisher.publishLog("7", 42L, "INFO", "step 10", "2026-10-17T00:00:00Z");

        verify(delegate).publish(eq("training-log"), eq(42L), anyMap());
    }

    @Test
    void publishesJobSnapshotWithJobTenant() {
        DomainEventPublisher delegate = mock(DomainEventPublisher.class);
        TrainingJobEventPublisher publisher = new TrainingJobEventPublisher(delegate);
        TrainingJob job = new TrainingJob();
        job.setId(7L);
        job.setTenantId(42L);
        job.setStatus(JobStatus.RUNNING);

        publisher.publish(job);

        verify(delegate).publish(eq("training-job"), eq(42L), anyMap());
    }
}
