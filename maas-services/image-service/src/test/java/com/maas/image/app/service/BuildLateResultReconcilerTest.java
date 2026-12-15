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
import com.maas.image.domain.vo.BuildEventView;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 迟到结果对账调度：回放已持久化 succeeded result 补记产物。 */
class BuildLateResultReconcilerTest {

    private static final String DIGEST = "sha256:" + "b".repeat(64);

    private static final String PAYLOAD = "{\"type\":\"result\",\"status\":\"succeeded\",\"image\":{"
            + "\"repository\":\"registry.example.com:15000/maas/app:1\",\"digest\":\"" + DIGEST + "\"}}";

    private BuildLateResultReconciler reconciler(BuildTaskRepository taskRepo, BuildTaskEventRepository eventRepo,
                                                 ImageArtifactRepository artifactRepo, BuildTaskService service) {
        return new BuildLateResultReconciler(taskRepo, eventRepo, artifactRepo, service, new ObjectMapper(),
                true, 24, 200);
    }

    private static BuildTask task(long id) {
        BuildTask t = new BuildTask();
        t.setId(id);
        t.setStatus(BuildStatus.SUCCEEDED);
        t.setFinishedAt(OffsetDateTime.now());
        return t;
    }

    @Test
    void reconcilesTaskWithSucceededEventAndNoArtifact() {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        BuildTaskService service = Mockito.mock(BuildTaskService.class);

        when(taskRepo.listFinishedSince(any(), anyInt())).thenReturn(List.of(task(11L)));
        when(artifactRepo.findByBuildId(11L)).thenReturn(Optional.empty());
        BuildEventView view = new BuildEventView(1L, 11L, "result", PAYLOAD, OffsetDateTime.now(),
                null, null, null, "system", 1L);
        when(eventRepo.listAfter(eq(11L), eq(0L), anyInt())).thenReturn(List.of(view));
        when(service.reconcileLateResult(any(), any(), any())).thenReturn(true);

        reconciler(taskRepo, eventRepo, artifactRepo, service).scan();

        verify(service).reconcileLateResult(any(BuildTask.class), any(JsonNode.class), eq("reconciler"));
    }

    @Test
    void skipsTaskWithExistingArtifact() {
        BuildTaskRepository taskRepo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository eventRepo = Mockito.mock(BuildTaskEventRepository.class);
        ImageArtifactRepository artifactRepo = Mockito.mock(ImageArtifactRepository.class);
        BuildTaskService service = Mockito.mock(BuildTaskService.class);

        when(taskRepo.listFinishedSince(any(), anyInt())).thenReturn(List.of(task(12L)));
        when(artifactRepo.findByBuildId(12L))
                .thenReturn(Optional.of(new BuildArtifactView(5L, "repo", DIGEST, 1L, "[]", "1")));

        reconciler(taskRepo, eventRepo, artifactRepo, service).scan();

        verify(service, never()).reconcileLateResult(any(), any(), any());
        verify(eventRepo, never()).listAfter(any(), anyInt(), anyInt());
    }
}
