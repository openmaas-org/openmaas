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

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** stop 必须进入 STOPPING 并下发 runtime cancel。 */
class InferenceCommandServiceStopTest {

    @Test
    void stopRequestsRuntimeCancel() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        ArtifactCatalogClient artifact = Mockito.mock(ArtifactCatalogClient.class);
        InferenceDispatchService dispatch = Mockito.mock(InferenceDispatchService.class);
        SchedulerPolicyClient policy = Mockito.mock(SchedulerPolicyClient.class);
        com.maas.serving.app.support.InferenceEventPublisher events =
                Mockito.mock(com.maas.serving.app.support.InferenceEventPublisher.class);
        InferenceVersionService versions = Mockito.mock(InferenceVersionService.class);
        InferenceCommandService service = new InferenceCommandService(repo, artifact, dispatch, policy, events, versions);

        InferenceInstance instance = new InferenceInstance();
        instance.setId(1L);
        instance.setStatus(InstanceStatus.RUNNING);
        when(repo.findById(1L)).thenReturn(Optional.of(instance));
        when(dispatch.isServerOnline()).thenReturn(true);

        service.stop(1L);

        org.junit.jupiter.api.Assertions.assertEquals(InstanceStatus.STOPPING, instance.getStatus());
        verify(dispatch).cancelRuntime(instance, "stop");
    }
}
