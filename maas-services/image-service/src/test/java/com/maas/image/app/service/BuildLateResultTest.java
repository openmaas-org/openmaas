/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.vo.BuildArtifactView;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 迟到结果对账：终态/不可转任务收到 succeeded result → 补记产物，不改状态。 */
class BuildLateResultTest {

    private static final String DIGEST = "sha256:" + "a".repeat(64);

    private static final String RESULT_JSON = "{\"type\":\"result\",\"status\":\"succeeded\",\"image\":{"
            + "\"repository\":\"registry.example.com:15000/maas/app:1\",\"digest\":\"" + DIGEST + "\","
            + "\"sizeBytes\":123,\"platforms\":[\"linux/amd64\"]}}";

    private BuildTaskService service(BuildTaskRepository taskRepo, BuildTaskEventRepository eventRepo,
                                     ImageArtifactRepository artifactRepo, ImageMetricsService metrics,
                                     BuildTaskTransitionService fsm) {
        return new BuildTaskService(taskRepo, eventRepo, Mockito.mock(com.maas.image.domain.repository.ImageSpecRepository.class),
                artifactRepo, new ObjectMapper(), metrics,
                Mockito.mock(ImageSbomIngestService.class), Mockito.mock(ScannerService.class),
                Mockito.mock(ImageInspectionService.class), fsm,
                Mockito.mock(com.maas.image.app.support.BuildTtl.class),
                Mockito.mock(com.maas.image.app.support.BuildRetryPolicy.class),
                Mockito.mock(com.maas.image.app.support.SpecHasher.class),
                Mockito.mock(com.maas.image.app.support.SpecDependencies.class),
                Mockito.mock(com.maas.image.domain.repository.BaseImageRepository.class),
                Mockito.mock(com.maas.image.app.port.RegistryClient.class),
                Mockito.mock(ImageDispositionService.class),
                Mockito.mock(com.maas.image.domain.repository.ImageDependencyRepository.class),
                Mockito.mock(com.maas.image.app.port.NodeCatalog.class),
                "", "");
    }

    @Test
    void terminalTaskReconcilesArtifactWithoutStatusChange() {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        ImageMetricsService metrics = Mockito.mock(ImageMetricsService.class);
        BuildTaskTransitionService fsm = Mockito.mock(BuildTaskTransitionService.class);

        BuildTask task = new BuildTask();
        task.setId(7L);
        task.setStatus(BuildStatus.CANCELLED);
        when(taskRepo.findById(7L)).thenReturn(Optional.of(task));
        when(artifactRepo.findByBuildId(7L)).thenReturn(Optional.empty());
        when(artifactRepo.save(eq(7L), anyString(), eq("1"), eq(DIGEST), anyString(), eq(123L), any(),
                any(), any(), any())).thenReturn(99L);

        service(taskRepo, eventRepo, artifactRepo, metrics, fsm).ingestEvent(7L, RESULT_JSON);

        verify(artifactRepo).save(eq(7L), anyString(), eq("1"), eq(DIGEST), anyString(), eq(123L), any(),
                any(), any(), any());
        verify(eventRepo).append(eq(7L), eq("late_result"), anyString());
        verify(metrics).buildLateResult();
        verify(fsm, never()).transition(any(), any(), any(), any());
    }

    @Test
    void failedTaskReconcilesArtifactWithoutTransition() {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        ImageMetricsService metrics = Mockito.mock(ImageMetricsService.class);
        BuildTaskTransitionService fsm = Mockito.mock(BuildTaskTransitionService.class);

        BuildTask task = new BuildTask();
        task.setId(8L);
        task.setStatus(BuildStatus.FAILED);
        when(taskRepo.findById(8L)).thenReturn(Optional.of(task));
        when(artifactRepo.findByBuildId(8L)).thenReturn(Optional.empty());
        when(artifactRepo.save(any(), anyString(), any(), anyString(), anyString(), any(), any(),
                any(), any(), any())).thenReturn(100L);

        service(taskRepo, eventRepo, artifactRepo, metrics, fsm).ingestEvent(8L, RESULT_JSON);

        verify(artifactRepo).save(any(), anyString(), any(), anyString(), anyString(), any(), any(),
                any(), any(), any());
        verify(eventRepo).append(eq(8L), eq("late_result"), anyString());
        // FAILED 任务不改状态（无 PUSH_OK 边）
        verify(fsm, never()).transition(any(), any(), any(), any());
    }

    @Test
    void idempotentWhenArtifactExists() {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        ImageMetricsService metrics = Mockito.mock(ImageMetricsService.class);

        BuildTask task = new BuildTask();
        task.setId(9L);
        task.setStatus(BuildStatus.SUCCEEDED);
        JsonNode event;
        try {
            event = new ObjectMapper().readTree(RESULT_JSON);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        when(artifactRepo.findByBuildId(9L))
                .thenReturn(Optional.of(new BuildArtifactView(1L, "repo", DIGEST, 1L, "[]", "1")));

        boolean reconciled = service(taskRepo, eventRepo, artifactRepo, metrics,
                Mockito.mock(BuildTaskTransitionService.class)).reconcileLateResult(task, event, "reconciler");

        org.junit.jupiter.api.Assertions.assertFalse(reconciled);
        verify(artifactRepo, never()).save(any(), anyString(), any(), anyString(), anyString(), any(), any(),
                any(), any(), any());
        verify(metrics, never()).buildLateResult();
    }

    @Test
    void reusesExistingArtifactByDigestWithoutInsert() throws Exception {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        ImageMetricsService metrics = Mockito.mock(ImageMetricsService.class);

        BuildTask task = new BuildTask();
        task.setId(10L);
        task.setStatus(BuildStatus.FAILED);
        JsonNode event = new ObjectMapper().readTree(RESULT_JSON);
        when(artifactRepo.findByBuildId(10L)).thenReturn(Optional.empty());
        when(artifactRepo.findByRepoDigestTag(anyString(), eq(DIGEST), eq("1")))
                .thenReturn(Optional.of(new BuildArtifactView(55L, "repo", DIGEST, 1L, "[]", "1")));
        when(taskRepo.findById(10L)).thenReturn(Optional.of(task));

        boolean reconciled = service(taskRepo, eventRepo, artifactRepo, metrics,
                Mockito.mock(BuildTaskTransitionService.class)).reconcileLateResult(task, event, "reconciler");

        org.junit.jupiter.api.Assertions.assertTrue(reconciled);
        verify(artifactRepo, never()).save(any(), anyString(), any(), anyString(), anyString(), any(), any(),
                any(), any(), any());
        verify(eventRepo).append(eq(10L), eq("late_result"), anyString());
    }
}
