/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.port.BaseModelCatalogClient;
import com.maas.serving.domain.port.InferenceCommandPort;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.ServeAssignment;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

/** 节点注册对账只处理归属当前节点的实例。 */
class InferenceDispatchServiceReconcileTest {

    @Test
    void ignoresInstancesOwnedByOtherNodes() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceDispatchService dispatch = newDispatch(repo);
        InferenceInstance instance = runningInstance("model-inference-worker-1");
        when(repo.findByStatus(InstanceStatus.RUNNING)).thenReturn(List.of(instance));

        int failed = dispatch.reconcileOnRegister(List.of(), "model-server-1");

        assertEquals(0, failed);
        assertEquals(InstanceStatus.RUNNING, instance.getStatus());
        verify(repo, never()).update(instance);
    }

    @Test
    void marksOwnedInstanceFailedWhenRuntimeLost() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceDispatchService dispatch = newDispatch(repo);
        InferenceInstance instance = runningInstance("model-inference-worker-1");
        when(repo.findByStatus(InstanceStatus.RUNNING)).thenReturn(List.of(instance));

        int failed = dispatch.reconcileOnRegister(List.of(), "model-inference-worker-1");

        assertEquals(1, failed);
        assertEquals(InstanceStatus.FAILED, instance.getStatus());
        verify(repo).update(instance);
    }

    @Test
    void keepsCreatingWhenNoCompatibleRuntime() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceCommandPort commandPort = Mockito.mock(InferenceCommandPort.class);
        when(commandPort.isServerOnline(0L, "vllm")).thenReturn(false);
        InferenceDispatchService dispatch = new InferenceDispatchService(repo,
                Mockito.mock(ArtifactCatalogClient.class),
                Mockito.mock(BaseModelCatalogClient.class), commandPort,
                Mockito.mock(SchedulerPolicyClient.class), 8000);
        InferenceInstance instance = new InferenceInstance();
        instance.setId(2L);
        instance.setStatus(InstanceStatus.CREATING);
        instance.setEngine(Engine.VLLM);
        TenantContext.set(0L);
        try {
            dispatch.dispatchIfServerOnline(instance);
        } finally {
            TenantContext.clear();
        }
        assertEquals(InstanceStatus.CREATING, instance.getStatus());
        verify(repo, never()).update(instance);
        verify(commandPort, never()).assignServe(Mockito.any());
    }

    private InferenceDispatchService newDispatch(InferenceInstanceRepository repo) {
        return new InferenceDispatchService(repo,
                Mockito.mock(ArtifactCatalogClient.class),
                Mockito.mock(BaseModelCatalogClient.class),
                Mockito.mock(InferenceCommandPort.class),
                Mockito.mock(SchedulerPolicyClient.class), 8000);
    }

    private InferenceInstance runningInstance(String nodeName) {
        InferenceInstance instance = new InferenceInstance();
        instance.setId(1L);
        instance.setNodeName(nodeName);
        instance.setStatus(InstanceStatus.RUNNING);
        return instance;
    }
    @Test
    void endpointIdleTtlOverrideWinsOverRuntimePolicy() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceCommandPort commandPort = Mockito.mock(InferenceCommandPort.class);
        BaseModelCatalogClient bases = Mockito.mock(BaseModelCatalogClient.class);
        SchedulerPolicyClient policies = Mockito.mock(SchedulerPolicyClient.class);
        when(commandPort.isServerOnline(0L, "ollama")).thenReturn(true);
        when(commandPort.serverNodes(0L, "ollama")).thenReturn(List.of("w1"));
        when(bases.requireBaseModel(1L)).thenReturn(
                new BaseModelCatalogClient.BaseModelInfo(1L, "available", "s3://models/base"));
        when(policies.runtimePolicy("model-ollama-worker"))
                .thenReturn(new SchedulerPolicyClient.Policy(300, false, 2));
        InferenceDispatchService dispatch = new InferenceDispatchService(repo,
                Mockito.mock(ArtifactCatalogClient.class), bases, commandPort, policies, 8000);
        InferenceInstance instance = new InferenceInstance();
        instance.setId(3L);
        instance.setStatus(InstanceStatus.CREATING);
        instance.setEngine(Engine.OLLAMA);
        instance.setBaseModelId(1L);
        instance.setConfigJson("{\"idle_ttl_seconds\":0}");
        TenantContext.set(0L);
        try {
            dispatch.dispatchIfServerOnline(instance);
        } finally {
            TenantContext.clear();
        }
        ArgumentCaptor<ServeAssignment> captor = ArgumentCaptor.forClass(ServeAssignment.class);
        verify(commandPort).assignServe(captor.capture());
        assertEquals(0.0, captor.getValue().idleTtlSeconds());
    }

    @Test
    void missingEndpointIdleTtlInheritsRuntimePolicy() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceCommandPort commandPort = Mockito.mock(InferenceCommandPort.class);
        BaseModelCatalogClient bases = Mockito.mock(BaseModelCatalogClient.class);
        SchedulerPolicyClient policies = Mockito.mock(SchedulerPolicyClient.class);
        when(commandPort.isServerOnline(0L, "ollama")).thenReturn(true);
        when(commandPort.serverNodes(0L, "ollama")).thenReturn(List.of("w1"));
        when(bases.requireBaseModel(1L)).thenReturn(
                new BaseModelCatalogClient.BaseModelInfo(1L, "available", "s3://models/base"));
        when(policies.runtimePolicy("model-ollama-worker"))
                .thenReturn(new SchedulerPolicyClient.Policy(300, false, 2));
        InferenceDispatchService dispatch = new InferenceDispatchService(repo,
                Mockito.mock(ArtifactCatalogClient.class), bases, commandPort, policies, 8000);
        InferenceInstance instance = new InferenceInstance();
        instance.setId(4L);
        instance.setStatus(InstanceStatus.CREATING);
        instance.setEngine(Engine.OLLAMA);
        instance.setBaseModelId(1L);
        TenantContext.set(0L);
        try {
            dispatch.dispatchIfServerOnline(instance);
        } finally {
            TenantContext.clear();
        }
        ArgumentCaptor<ServeAssignment> captor = ArgumentCaptor.forClass(ServeAssignment.class);
        verify(commandPort).assignServe(captor.capture());
        assertEquals(300.0, captor.getValue().idleTtlSeconds());
    }

    @Test
    void allWorkersBusyReturnsEndpointBusy() {
        InferenceInstanceRepository repo = Mockito.mock(InferenceInstanceRepository.class);
        InferenceCommandPort commandPort = Mockito.mock(InferenceCommandPort.class);
        BaseModelCatalogClient bases = Mockito.mock(BaseModelCatalogClient.class);
        SchedulerPolicyClient policies = Mockito.mock(SchedulerPolicyClient.class);
        when(commandPort.isServerOnline(0L, "ollama")).thenReturn(true);
        when(commandPort.serverNodes(0L, "ollama")).thenReturn(List.of("w1", "w2"));
        when(repo.countActiveByNodeName(anyString(), eq(5L))).thenReturn(1L);
        when(bases.requireBaseModel(1L)).thenReturn(
                new BaseModelCatalogClient.BaseModelInfo(1L, "available", "s3://models/base"));
        when(policies.runtimePolicy("model-ollama-worker"))
                .thenReturn(new SchedulerPolicyClient.Policy(0, false, 2));
        InferenceDispatchService dispatch = new InferenceDispatchService(repo,
                Mockito.mock(ArtifactCatalogClient.class), bases, commandPort, policies, 8000);
        InferenceInstance instance = new InferenceInstance();
        instance.setId(5L);
        instance.setStatus(InstanceStatus.CREATING);
        instance.setEngine(Engine.OLLAMA);
        instance.setBaseModelId(1L);
        TenantContext.set(0L);
        try {
            BizException ex = assertThrows(BizException.class,
                    () -> dispatch.dispatchIfServerOnline(instance));
            assertEquals(ErrorCode.INFERENCE_ENDPOINT_BUSY, ex.getErrorCode());
        } finally {
            TenantContext.clear();
        }
        verify(commandPort, never()).assignServe(Mockito.any());
    }

}
