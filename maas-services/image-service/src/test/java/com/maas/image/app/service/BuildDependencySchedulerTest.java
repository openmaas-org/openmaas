/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.support.SpecDependencies;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.BuildTaskEventRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 依赖级联与复活联动（ADR-0012 F7b）。 */
class BuildDependencySchedulerTest {

    private static final String SPEC = "{\"spec\":{\"baseImage\":\"private/t/app:latest\","
            + "\"build\":{\"mode\":\"structured\"}},\"metadata\":{\"name\":\"consumer\"}}";

    @Test
    void cascadeAbandonAndRevive() {
        BuildTaskRepository repo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskEventRepository events = Mockito.mock(BuildTaskEventRepository.class);
        BuildTaskTransitionService fsm = Mockito.mock(BuildTaskTransitionService.class);
        BaseImageRepository bases = Mockito.mock(BaseImageRepository.class);
        BuildDependencyScheduler scheduler = new BuildDependencyScheduler(repo, events, fsm,
                new SpecDependencies(), bases, 1800000, Mockito.mock(ImageMetricsService.class));

        BuildTask waiting = new BuildTask();
        waiting.setId(10L);
        waiting.setStatus(BuildStatus.PENDING);
        waiting.setSpecJson(SPEC);
        when(repo.listWaitingDependency(200)).thenReturn(List.of(waiting));

        BuildTask producer = new BuildTask();
        producer.setId(1L);
        producer.setStatus(BuildStatus.ABANDONED);
        when(repo.findLatestByOutputRepository("private/t/app")).thenReturn(Optional.of(producer));
        when(bases.findByRepository("private/t/app")).thenReturn(Optional.empty());

        BuildTask abandoned = new BuildTask();
        abandoned.setId(11L);
        abandoned.setStatus(BuildStatus.ABANDONED);
        abandoned.setErrorCode("DEPENDENCY_FAILED");
        abandoned.setSpecJson(SPEC);
        when(repo.listAbandonedByDependency(200)).thenReturn(List.of(abandoned));
        BuildTask revivedUpstream = new BuildTask();
        revivedUpstream.setId(1L);
        revivedUpstream.setStatus(BuildStatus.PENDING);
        when(repo.findLatestByOutputRepository("private/t/app")).thenReturn(Optional.of(producer), Optional.of(revivedUpstream));
        when(fsm.transition(eq(11L), eq(BuildEvent.REVIVE), any(), any())).thenReturn(abandoned);
        when(fsm.transition(eq(10L), eq(BuildEvent.REJECT), any(), any())).thenReturn(waiting);

        scheduler.scan();

        verify(fsm).transition(eq(10L), eq(BuildEvent.REJECT), any(), any());
        verify(fsm).transition(eq(11L), eq(BuildEvent.REVIVE), any(), any());
    }
}
