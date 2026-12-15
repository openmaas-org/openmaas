/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.app.service.TrainingCheckpointService;
import com.maas.training.app.service.TrainingHeartbeatService;
import com.maas.training.app.service.TrainingRuntimeStore;
import com.maas.training.app.support.TrainingJobEventPublisher;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TASK_PROGRESS 处理：运行时指标点与 SSE 增量事件。 */
class TaskProgressHandlerTest {

    @Test
    void publishesRuntimeEventWithTaskTenantAndPoint() throws Exception {
        TrainingJobRepository repo = mock(TrainingJobRepository.class);
        TrainingRuntimeStore store = mock(TrainingRuntimeStore.class);
        TrainingHeartbeatService heartbeat = mock(TrainingHeartbeatService.class);
        TrainingCheckpointService checkpoints = mock(TrainingCheckpointService.class);
        TrainingJobEventPublisher publisher = mock(TrainingJobEventPublisher.class);
        ObjectMapper objectMapper = new ObjectMapper();

        TrainingJob job = new TrainingJob();
        job.setId(7L);
        job.setTenantId(42L);
        job.setStatus(JobStatus.RUNNING);
        when(repo.findById(7L)).thenReturn(Optional.of(job));

        TrainingRuntimeStore.MetricPoint point = new TrainingRuntimeStore.MetricPoint(
                10L, 1.0, 0.5, 0.0002, 1.1);
        when(store.onProgress(eq("7"), eq("train"), eq(25), eq(10L), eq(100L), any()))
                .thenReturn(point);

        JsonNode metrics = objectMapper.readTree(
                "{\"loss\":0.5,\"learningRate\":0.0002,\"gradNorm\":1.1,\"epoch\":1.0}");
        TaskProgressHandler handler = new TaskProgressHandler(
                repo, store, objectMapper, heartbeat, checkpoints, publisher);

        handler.handle("7", new WsPayloads.TaskProgress("train", 25, 10L, 100L, metrics, null));

        verify(publisher).publishRuntime(eq("7"), eq(42L), eq("train"), eq(25),
                eq(10L), eq(100L), any(), eq(point));
    }
}
