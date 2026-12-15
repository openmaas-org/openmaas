/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.repository.InferenceRouteEventRepository;
import com.maas.serving.domain.repository.InferenceRouteRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.serving.domain.entity.InferenceRouteEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 推理路由 sticky 解析测试。
 */
class InferenceRouteServiceTest {

    private final InferenceRouteRepository routeRepository = mock(InferenceRouteRepository.class);
    private final InferenceRouteEventRepository eventRepository = mock(InferenceRouteEventRepository.class);
    private final InferenceInstanceRepository instanceRepository = mock(InferenceInstanceRepository.class);
    private final InferenceRouteService service = new InferenceRouteService(
            routeRepository, eventRepository, instanceRepository, new ObjectMapper(),
            mock(InferenceRouteAlertNotifier.class));

    @Test
    void sameSessionResolvesToSameEndpoint() {
        InferenceRoute route = route(50);
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route));
        when(instanceRepository.findById(10L)).thenReturn(Optional.of(running(10L)));
        when(instanceRepository.findById(20L)).thenReturn(Optional.of(running(20L)));

        InferenceRouteService.ResolveResult first = service.resolve(1L, "session-a");
        InferenceRouteService.ResolveResult second = service.resolve(1L, "session-a");

        assertEquals(first.endpointId(), second.endpointId());
        assertEquals(first.branch(), second.branch());
    }

    @Test
    void fullWeightResolvesCanary() {
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route(100)));
        when(instanceRepository.findById(20L)).thenReturn(Optional.of(running(20L)));

        InferenceRouteService.ResolveResult result = service.resolve(1L, "s");

        assertEquals(20L, result.endpointId());
        assertEquals("canary", result.branch());
    }

    @Test
    void fullWeightCanaryNotRunningFallsBackToStable() {
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route(100)));
        when(instanceRepository.findById(10L)).thenReturn(Optional.of(running(10L)));
        when(instanceRepository.findById(20L)).thenReturn(Optional.of(new InferenceInstance()));

        InferenceRouteService.ResolveResult result = service.resolve(1L, "s");

        assertEquals(10L, result.endpointId());
        assertEquals("stable", result.branch());
    }

    @Test
    void canaryNotRunningFallsBackToStable() {
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route(50)));
        when(instanceRepository.findById(10L)).thenReturn(Optional.of(running(10L)));
        when(instanceRepository.findById(20L)).thenReturn(Optional.of(new InferenceInstance()));

        InferenceRouteService.ResolveResult result = service.resolve(1L, "s");

        assertEquals(10L, result.endpointId());
        assertEquals("stable", result.branch());
    }

    @Test
    void manualRollbackSetsZeroAndWritesEvent() {
        InferenceRoute route = route(20);
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route));

        InferenceRoute result = service.manualRollback(1L, "operator test");

        assertEquals(0, result.getCanaryWeight());
        assertEquals("rolled_back", result.getStatus());
        ArgumentCaptor<InferenceRouteEvent> captor =
                ArgumentCaptor.forClass(InferenceRouteEvent.class);
        verify(eventRepository).save(captor.capture());
        assertEquals("manual_rollback", captor.getValue().getEventType());
        assertEquals(20, captor.getValue().getFromWeight());
    }

    @Test
    void invalidPolicyIsRejected() {
        InferenceRoute route = route(20);
        when(routeRepository.findById(0L, 1L)).thenReturn(Optional.of(route));

        assertThrows(BizException.class, () -> service.updatePolicy(1L, "not-json"));
    }

    private static InferenceRoute route(int weight) {
        InferenceRoute route = new InferenceRoute();
        route.setId(1L);
        route.setTenantId(0L);
        route.setStableEndpointId(10L);
        route.setCanaryEndpointId(20L);
        route.setCanaryWeight(weight);
        route.setStatus(weight == 0 ? "draft" : "canary");
        return route;
    }

    private static InferenceInstance running(Long id) {
        InferenceInstance instance = new InferenceInstance();
        instance.setId(id);
        instance.markRunning("http://127.0.0.1:" + id);
        return instance;
    }
}
