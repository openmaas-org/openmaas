/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.support.BuildRetryPolicy;
import com.maas.image.app.support.BuildTtl;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 心跳/TTL 巡检（ADR-0012 F4）。 */
class BuildTaskWatchdogTest {

    @Test
    void timeoutRunningAndReapCancelling() {
        BuildTaskRepository repo = Mockito.mock(BuildTaskRepository.class);
        BuildTaskTransitionService fsm = Mockito.mock(BuildTaskTransitionService.class);
        BuildTtl ttl = new BuildTtl(300000, 300000, 3600000, 600000, 300000);
        BuildTaskWatchdog watchdog = new BuildTaskWatchdog(repo, fsm, ttl, new BuildRetryPolicy(30000, 300000, 0.2),
                Mockito.mock(ImageMetricsService.class));

        BuildTask running = new BuildTask();
        running.setId(1L);
        running.setStatus(BuildStatus.RUNNING);
        running.setPhase("building");
        when(repo.listRunningTimedOut(any(), eq(200))).thenReturn(List.of(running));

        BuildTask cancelling = new BuildTask();
        cancelling.setId(2L);
        cancelling.setStatus(BuildStatus.CANCELLING);
        cancelling.setVersion(0);
        when(repo.listCancellingStale(any(), eq(200))).thenReturn(List.of(cancelling));
        when(repo.casUpdate(eq(2L), eq("cancelling"), eq(0), any())).thenReturn(1);

        watchdog.scan();

        verify(fsm, times(1)).transition(eq(1L), eq(BuildEvent.TIMEOUT), eq("system"), any());
        verify(repo, times(1)).casUpdate(eq(2L), eq("cancelling"), eq(0), any());
    }
}
