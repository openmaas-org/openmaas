/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.app.handler.TaskResultHandler;
import com.maas.training.app.support.TrainingJobEventPublisher;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.ArtifactRegistrar;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

/** QOS checkpoint 抢占结果：cancelled + pauseReason 必须落 PAUSED。 */
class TaskResultHandlerTest {

    private final TrainingJobRepository repository = Mockito.mock(TrainingJobRepository.class);
    private final ArtifactRegistrar artifactRegistrar = Mockito.mock(ArtifactRegistrar.class);
    private final TrainingJobEventPublisher publisher = Mockito.mock(TrainingJobEventPublisher.class);

    @Test
    void qosCheckpointCancelledMarksPaused() throws Exception {
        TrainingJob job = new TrainingJob();
        job.setId(7L);
        job.setStatus(JobStatus.RUNNING);
        Mockito.when(repository.findById(7L)).thenReturn(Optional.of(job));
        ObjectMapper mapper = new ObjectMapper();
        JsonNode metrics = mapper.readTree(
                "{\"pauseReason\":\"qos_checkpoint\",\"checkpointPath\":\"s3://b/ckpt/\"}");
        TaskResultHandler handler = new TaskResultHandler(
                repository, artifactRegistrar, publisher, mapper);

        handler.handle("7", new WsPayloads.TaskResult(
                "cancelled", null, null, null, metrics, null, null));

        assertEquals(JobStatus.PAUSED, job.getStatus());
        assertEquals("checkpoint", job.getPauseMode());
        assertEquals("s3://b/ckpt/", job.getCheckpointPath());
        verify(repository).update(job);
        verify(publisher).publish(job);
    }
}
