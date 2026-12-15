/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.domain.port.TrainingCommandPort;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import com.maas.training.domain.repository.TrainingJobRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 容器化派发：验证/测试集 URI 透传到配方渲染（job.py 一次性作业）。 */
class TrainingJobDispatchServiceTest {

    @Test
    void containerizedDispatchPassesValidationAndTestUris() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob job = new TrainingJob();
        job.setId(42L);
        job.setStatus(JobStatus.PENDING);
        job.setBaseModelId(1L);
        job.setDatasetId(2L);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setValidationDatasetId(7L);
        job.setTestDatasetId(8L);

        when(node.containerized()).thenReturn(true);
        when(catalog.requireBaseModel(1L)).thenReturn(item(1L, "s3://m"));
        when(catalog.requireDataset(2L)).thenReturn(item(2L, "s3://d"));
        when(catalog.requireDataset(7L)).thenReturn(item(7L, "s3://val"));
        when(catalog.requireDataset(8L)).thenReturn(item(8L, "s3://test"));
        when(node.candidates(eq(20), nullable(String.class)))
                .thenReturn(List.of(new NodeJobClient.NodeCandidate("n1", "10.0.0.1", "cpu", "amd64")));
        when(node.archOf("n1")).thenReturn("amd64");
        when(node.startOn(any(), any(), any())).thenReturn("engine-1");
        when(recipe.buildSpec(anyString(), anyString(), anyString(), anyString(), any(), anyInt(), any(),
                any(), any(), anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyString(), any()))
                .thenReturn(Map.of("image", "img"));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        ArgumentCaptor<String> validation = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> test = ArgumentCaptor.forClass(String.class);
        verify(recipe).buildSpec(anyString(), eq("s3://m"), eq("s3://d"), anyString(), any(), anyInt(), any(),
                any(), any(), anyString(), any(), anyString(), anyLong(), anyString(),
                validation.capture(), test.capture(), any());
        assertEquals("s3://val", validation.getValue());
        assertEquals("s3://test", test.getValue());
    }

    private static CatalogClient.CatalogItem item(long id, String uri) {
        return new CatalogClient.CatalogItem("dataset", id, "n" + id, "ready", uri);
    }

    @Test
    void containerizedDispatchUsesManifestSplits() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob job = new TrainingJob();
        job.setId(44L);
        job.setStatus(JobStatus.PENDING);
        job.setBaseModelId(1L);
        job.setDatasetId(2L);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTrainSplit("train");
        job.setValidationSplit("val");
        job.setTestSplit("test");

        when(node.containerized()).thenReturn(true);
        when(catalog.requireBaseModel(1L)).thenReturn(item(1L, "s3://m"));
        when(catalog.requireDataset(2L)).thenReturn(item(2L, "s3://d"));
        when(catalog.requireTrainingSplit(2L, "train"))
                .thenReturn(new CatalogClient.TrainingSplit("s3://d/data/train/", 10L, "c"));
        when(catalog.requireTrainingSplit(2L, "val"))
                .thenReturn(new CatalogClient.TrainingSplit("s3://d/data/val/", 2L, "c"));
        when(catalog.requireTrainingSplit(2L, "test"))
                .thenReturn(new CatalogClient.TrainingSplit("s3://d/data/test/", 2L, "c"));
        when(node.candidates(eq(20), nullable(String.class)))
                .thenReturn(List.of(new NodeJobClient.NodeCandidate("n1", "10.0.0.1", "cpu", "amd64")));
        when(node.archOf("n1")).thenReturn("amd64");
        when(node.startOn(any(), any(), any())).thenReturn("engine-1");
        when(recipe.buildSpec(anyString(), anyString(), anyString(), anyString(), any(), anyInt(), any(),
                any(), any(), anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyString(), any()))
                .thenReturn(Map.of("image", "img"));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        ArgumentCaptor<String> train = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> validation = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> test = ArgumentCaptor.forClass(String.class);
        verify(recipe).buildSpec(anyString(), eq("s3://m"), train.capture(), anyString(),
                any(), anyInt(), any(), any(), any(), anyString(), any(), anyString(), anyLong(),
                anyString(), validation.capture(), test.capture(), any());
        assertEquals("s3://d/data/train/", train.getValue());
        assertEquals("s3://d/data/val/", validation.getValue());
        assertEquals("s3://d/data/test/", test.getValue());
    }

    @Test
    void jetsonNodeUsesCudaJetsonImageVendor() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob job = new TrainingJob();
        job.setId(43L);
        job.setStatus(JobStatus.PENDING);
        job.setBaseModelId(1L);
        job.setDatasetId(2L);
        job.setGpuCount(1);
        job.setNodeCount(1);

        when(node.containerized()).thenReturn(true);
        when(catalog.requireBaseModel(1L)).thenReturn(item(1L, "s3://m"));
        when(catalog.requireDataset(2L)).thenReturn(item(2L, "s3://d"));
        when(node.candidates(eq(20), nullable(String.class)))
                .thenReturn(List.of(new NodeJobClient.NodeCandidate("j1", "10.0.0.2", "nvidia", "arm64")));
        when(node.archOf("j1")).thenReturn("arm64");
        when(node.startOn(any(), any(), any())).thenReturn("engine-j1");
        when(recipe.buildSpec(anyString(), anyString(), anyString(), anyString(), any(), anyInt(), any(),
                any(), any(), anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyString(), any()))
                .thenReturn(Map.of("image", "img"));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        ArgumentCaptor<String> vendor = ArgumentCaptor.forClass(String.class);
        verify(recipe).buildSpec(anyString(), anyString(), anyString(), anyString(), any(), anyInt(), any(),
                any(), any(), vendor.capture(), any(), anyString(), anyLong(), eq("arm64"), any(), any(), any());
        assertEquals("cuda-jetson", vendor.getValue());
    }

    @Test
    void gpuSlotBusyKeepsJobQueued() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob running = new TrainingJob();
        running.setId(100L);
        running.setStatus(JobStatus.RUNNING);
        running.setGpuCount(1);
        running.setTargetNodeId("n1");

        TrainingJob job = new TrainingJob();
        job.setId(101L);
        job.setStatus(JobStatus.PENDING);
        job.setBaseModelId(1L);
        job.setDatasetId(2L);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTargetNodeId("n1");

        when(node.containerized()).thenReturn(true);
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of(running));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        assertEquals(JobStatus.QUEUED, job.getStatus());
        verify(node, Mockito.never()).startOn(any(), any(), any());
    }

    @Test
    void pausedGpuJobAlsoHoldsSlot() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob paused = new TrainingJob();
        paused.setId(200L);
        paused.setStatus(JobStatus.PAUSED);
        paused.setPauseMode("freeze");
        paused.setGpuCount(1);
        paused.setTargetNodeId("n1");

        TrainingJob job = new TrainingJob();
        job.setId(201L);
        job.setStatus(JobStatus.PENDING);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTargetNodeId("n1");

        when(node.containerized()).thenReturn(true);
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of());
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of(paused));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        assertEquals(JobStatus.QUEUED, job.getStatus());
        verify(node, Mockito.never()).startOn(any(), any(), any());
    }

    @Test
    void stalePausedJobWithoutFreezeDoesNotHoldSlot() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);

        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));

        TrainingJob stale = new TrainingJob();
        stale.setId(300L);
        stale.setStatus(JobStatus.PAUSED);
        stale.setGpuCount(1);
        stale.setTargetNodeId("n1");

        TrainingJob job = new TrainingJob();
        job.setId(301L);
        job.setStatus(JobStatus.PENDING);
        job.setBaseModelId(1L);
        job.setDatasetId(2L);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTargetNodeId("n1");

        when(node.containerized()).thenReturn(true);
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of());
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of(stale));
        when(catalog.requireBaseModel(1L)).thenReturn(item(1L, "s3://m"));
        when(catalog.requireDataset(2L)).thenReturn(item(2L, "s3://d"));
        when(node.archOf("n1")).thenReturn("amd64");
        when(node.startOn(any(), any(), any())).thenReturn("engine-301");
        when(recipe.buildSpec(anyString(), anyString(), anyString(), anyString(), any(), anyInt(), any(),
                any(), any(), anyString(), any(), anyString(), anyLong(), anyString(), anyString(), anyString(), any()))
                .thenReturn(Map.of("image", "img"));

        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }

        assertEquals(JobStatus.RUNNING, job.getStatus());
        verify(node).startOn(any(), any(), any());
    }

    @Test
    void nodeAdmissionQueuesWhenMemoryInsufficient() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);
        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));
        TrainingJob job = new TrainingJob();
        job.setId(401L);
        job.setStatus(JobStatus.PENDING);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTargetNodeId("n1");
        when(node.containerized()).thenReturn(true);
        when(node.capacityOf("n1")).thenReturn(new NodeJobClient.NodeCapacity("n1", 32, 32768L, 8192L, 102400L));
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of());
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of());
        when(recipe.resourcesOf(any(), any(), anyInt())).thenReturn(Map.of("cpu", 8, "memory", 32768));
        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }
        assertEquals(JobStatus.QUEUED, job.getStatus());
        verify(node, Mockito.never()).startOn(any(), any(), any());
    }

    @Test
    void nodeAdmissionQueuesWhenDiskBelowWatermark() {
        TrainingJobRepository repo = Mockito.mock(TrainingJobRepository.class);
        CatalogClient catalog = Mockito.mock(CatalogClient.class);
        TrainingCommandPort port = Mockito.mock(TrainingCommandPort.class);
        NodeJobClient node = Mockito.mock(NodeJobClient.class);
        TrainerRecipeService recipe = Mockito.mock(TrainerRecipeService.class);
        TrainingJobDispatchService service = new TrainingJobDispatchService(
                repo, catalog, port, node, recipe, "maas-artifacts", "training", 29500,
                new com.maas.training.app.support.OutputPrefixResolver("maas-artifacts", "training"));
        TrainingJob job = new TrainingJob();
        job.setId(402L);
        job.setStatus(JobStatus.PENDING);
        job.setGpuCount(1);
        job.setNodeCount(1);
        job.setTargetNodeId("n1");
        when(node.containerized()).thenReturn(true);
        when(node.capacityOf("n1")).thenReturn(new NodeJobClient.NodeCapacity("n1", 32, 65536L, 32768L, 10240L));
        when(repo.findByStatus(JobStatus.RUNNING)).thenReturn(List.of());
        when(repo.findByStatus(JobStatus.PAUSED)).thenReturn(List.of());
        when(recipe.resourcesOf(any(), any(), anyInt())).thenReturn(Map.of("cpu", 8, "memory", 32768));
        TenantContext.set(0L);
        try {
            service.dispatchIfTrainerOnline(job);
        } finally {
            TenantContext.clear();
        }
        assertEquals(JobStatus.QUEUED, job.getStatus());
        verify(node, Mockito.never()).startOn(any(), any(), any());
    }
}
