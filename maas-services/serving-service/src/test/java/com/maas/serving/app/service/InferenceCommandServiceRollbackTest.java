/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.mockito.Mockito.when;

/** 同端点回滚：仅 stopped/failed，切 artifact 后保持 stopped。 */
class InferenceCommandServiceRollbackTest {

    @Test
    void rollbackSwitchesArtifactOnStoppedEndpoint() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        ArtifactCatalogClient artifacts = Mockito.mock(ArtifactCatalogClient.class);
        InferenceDispatchService dispatch = Mockito.mock(InferenceDispatchService.class);
        SchedulerPolicyClient policy = Mockito.mock(SchedulerPolicyClient.class);
        com.maas.serving.app.support.InferenceEventPublisher events =
                Mockito.mock(com.maas.serving.app.support.InferenceEventPublisher.class);
        InferenceVersionService versions = Mockito.mock(InferenceVersionService.class);
        InferenceCommandService service = new InferenceCommandService(repo, artifacts, dispatch, policy, events, versions);

        InferenceInstance instance = new InferenceInstance();
        instance.setId(10L);
        instance.setStatus(InstanceStatus.STOPPED);
        instance.setBaseModelId(1L);
        instance.setArtifactId(100L);
        when(repo.findById(10L)).thenReturn(Optional.of(instance));
        when(artifacts.requireArtifact(101L)).thenReturn(
                new ArtifactCatalogClient.ArtifactInfo(101L, "new-lora", "available",
                        "adapter", "s3://b/a/", "safetensors", 1L, "lora"));

        service.rollback(10L, 101L);

        org.junit.jupiter.api.Assertions.assertEquals(101L, instance.getArtifactId());
        org.junit.jupiter.api.Assertions.assertEquals("new-lora", instance.getLoraName());
        org.junit.jupiter.api.Assertions.assertEquals(InstanceStatus.STOPPED, instance.getStatus());
    }
}
