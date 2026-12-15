/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.dataset.app.service.DatasetLineageService;
import com.maas.dataset.app.service.DatasetTransformService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetSubsetRepository;
import com.maas.dataset.domain.repository.DatasetTransformTaskRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 训练版本物化：按 split 触发派生任务。 */
class DatasetTransformControllerTest {

    @Test
    void materializeTrainingVersionTriggersSplit() {
        DatasetTransformService transform = mock(DatasetTransformService.class);
        DatasetRepository datasets = mock(DatasetRepository.class);
        DatasetTransformTask task = new DatasetTransformTask();
        task.setId(9L);
        task.setStatus(com.maas.dataset.domain.vo.DatasetTransformStatus.PENDING);
        Dataset src = new Dataset();
        src.setId(1L);
        src.setVersion(2);
        src.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v2/");
        when(datasets.findById(1L)).thenReturn(Optional.of(src));
        when(transform.trigger(eq(1L), eq(2), anyString(), anyString(), anyString())).thenReturn(task);

        new DatasetTransformController(transform, mock(DatasetTransformTaskRepository.class), datasets,
                mock(DatasetLineageService.class), mock(DatasetSubsetRepository.class), new ObjectMapper())
                .materializeTrainingVersion(1L, Map.of("ratios", Map.of("train", 0.8, "val", 0.1, "test", 0.1)));

        ArgumentCaptor<String> ops = ArgumentCaptor.forClass(String.class);
        verify(transform).trigger(eq(1L), eq(2), anyString(), eq("s3://maas-datasets/datasets/tenant-0/demo/v3/"),
                ops.capture());
        assertTrue(ops.getValue().contains("\"type\":\"split\""));
        assertTrue(ops.getValue().contains("\"train\":0.8"));
    }

    @Test
    void materializeFromSubsetRecipeUsesUnusedBucket() {
        DatasetTransformService transform = mock(DatasetTransformService.class);
        DatasetRepository datasets = mock(DatasetRepository.class);
        DatasetSubsetRepository subsets = mock(DatasetSubsetRepository.class);
        DatasetTransformTask task = new DatasetTransformTask();
        task.setId(11L);
        task.setStatus(com.maas.dataset.domain.vo.DatasetTransformStatus.PENDING);
        Dataset src = new Dataset();
        src.setId(1L);
        src.setVersion(2);
        src.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v2/");
        com.maas.dataset.domain.entity.DatasetSubset subset = new com.maas.dataset.domain.entity.DatasetSubset();
        subset.setId(100L);
        subset.setDatasetId(1L);
        subset.setDatasetVersion(2);
        subset.setKind(com.maas.dataset.domain.vo.DatasetSubsetKind.TRAIN);
        subset.setStrategy(com.maas.dataset.domain.vo.DatasetSubsetStrategy.RATIO);
        subset.setRatio(new java.math.BigDecimal("0.8"));
        when(datasets.findById(1L)).thenReturn(Optional.of(src));
        when(subsets.findById(100L)).thenReturn(Optional.of(subset));
        when(transform.trigger(eq(1L), eq(2), anyString(), anyString(), anyString())).thenReturn(task);

        new DatasetTransformController(transform, mock(DatasetTransformTaskRepository.class), datasets,
                mock(DatasetLineageService.class), subsets, new ObjectMapper())
                .materializeTrainingVersion(1L, Map.of("subsets", Map.of("train", "100")));

        ArgumentCaptor<String> ops = ArgumentCaptor.forClass(String.class);
        verify(transform).trigger(eq(1L), eq(2), anyString(), anyString(), ops.capture());
        assertTrue(ops.getValue().contains("\"train\":0.8"));
        assertTrue(ops.getValue().contains("\"__unused\""));
    }

    @Test
    void materializeFromDirectorySubsetUsesCopySplits() {
        DatasetTransformService transform = mock(DatasetTransformService.class);
        DatasetRepository datasets = mock(DatasetRepository.class);
        DatasetSubsetRepository subsets = mock(DatasetSubsetRepository.class);
        DatasetTransformTask task = new DatasetTransformTask();
        task.setId(12L);
        task.setStatus(com.maas.dataset.domain.vo.DatasetTransformStatus.PENDING);
        Dataset src = new Dataset();
        src.setId(1L);
        src.setVersion(2);
        src.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v2/");
        com.maas.dataset.domain.entity.DatasetSubset subset = new com.maas.dataset.domain.entity.DatasetSubset();
        subset.setId(101L);
        subset.setDatasetId(1L);
        subset.setDatasetVersion(2);
        subset.setKind(com.maas.dataset.domain.vo.DatasetSubsetKind.TRAIN);
        subset.setName("train-80");
        subset.setStrategy(com.maas.dataset.domain.vo.DatasetSubsetStrategy.DIRECTORY);
        subset.setSelectionJson("{\"strategy\":\"directory\",\"directory\":\"train-src\"}");
        when(datasets.findById(1L)).thenReturn(Optional.of(src));
        when(subsets.findById(101L)).thenReturn(Optional.of(subset));
        when(transform.trigger(eq(1L), eq(2), anyString(), anyString(), anyString())).thenReturn(task);

        new DatasetTransformController(transform, mock(DatasetTransformTaskRepository.class), datasets,
                mock(DatasetLineageService.class), subsets, new ObjectMapper())
                .materializeTrainingVersion(1L, Map.of("subsets", Map.of("train", "101")));

        ArgumentCaptor<String> ops = ArgumentCaptor.forClass(String.class);
        verify(transform).trigger(eq(1L), eq(2), anyString(), anyString(), ops.capture());
        assertTrue(ops.getValue().contains("\"type\":\"copy-splits\""));
        assertTrue(ops.getValue().contains("\"train\":\"train-src\""));
    }

    @Test
    void materializeFromManualSubsetUsesCopyFiles() {
        DatasetTransformService transform = mock(DatasetTransformService.class);
        DatasetRepository datasets = mock(DatasetRepository.class);
        DatasetSubsetRepository subsets = mock(DatasetSubsetRepository.class);
        DatasetTransformTask task = new DatasetTransformTask();
        task.setId(13L);
        task.setStatus(com.maas.dataset.domain.vo.DatasetTransformStatus.PENDING);
        Dataset src = new Dataset();
        src.setId(1L);
        src.setVersion(2);
        src.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v2/");
        com.maas.dataset.domain.entity.DatasetSubset subset = new com.maas.dataset.domain.entity.DatasetSubset();
        subset.setId(102L);
        subset.setDatasetId(1L);
        subset.setDatasetVersion(2);
        subset.setKind(com.maas.dataset.domain.vo.DatasetSubsetKind.TRAIN);
        subset.setName("custom-train");
        subset.setStrategy(com.maas.dataset.domain.vo.DatasetSubsetStrategy.MANUAL);
        subset.setSelectionJson("{\"files\":[\"train/a.jsonl\"]}");
        when(datasets.findById(1L)).thenReturn(Optional.of(src));
        when(subsets.findById(102L)).thenReturn(Optional.of(subset));
        when(transform.trigger(eq(1L), eq(2), anyString(), anyString(), anyString())).thenReturn(task);

        new DatasetTransformController(transform, mock(DatasetTransformTaskRepository.class), datasets,
                mock(DatasetLineageService.class), subsets, new ObjectMapper())
                .materializeTrainingVersion(1L, Map.of("subsets", Map.of("train", "102")));

        ArgumentCaptor<String> ops = ArgumentCaptor.forClass(String.class);
        verify(transform).trigger(eq(1L), eq(2), anyString(), anyString(), ops.capture());
        assertTrue(ops.getValue().contains("\"type\":\"copy-files\""));
        assertTrue(ops.getValue().contains("\"train\":[\"train/a.jsonl\"]"));
    }

    @Test
    void materializeFileSourceUsesVersionDirectory() {
        DatasetTransformService transform = mock(DatasetTransformService.class);
        DatasetRepository datasets = mock(DatasetRepository.class);
        DatasetTransformTask task = new DatasetTransformTask();
        task.setId(10L);
        task.setStatus(com.maas.dataset.domain.vo.DatasetTransformStatus.PENDING);
        Dataset src = new Dataset();
        src.setId(2L);
        src.setVersion(1);
        src.setStorageUri("s3://maas-datasets/datasets/tenant-0/demo/v1/data.jsonl");
        when(datasets.findById(2L)).thenReturn(Optional.of(src));
        when(transform.trigger(eq(2L), eq(1), anyString(), anyString(), anyString())).thenReturn(task);

        new DatasetTransformController(transform, mock(DatasetTransformTaskRepository.class), datasets,
                mock(DatasetLineageService.class), mock(DatasetSubsetRepository.class), new ObjectMapper())
                .materializeTrainingVersion(2L, Map.of("ratios", Map.of("train", 0.8, "val", 0.1, "test", 0.1)));

        verify(transform).trigger(eq(2L), eq(1), eq("s3://maas-datasets/datasets/tenant-0/demo/v1/"),
                eq("s3://maas-datasets/datasets/tenant-0/demo/v2/"), anyString());
    }
}
