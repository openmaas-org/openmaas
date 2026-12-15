/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanEdge;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.adapter.web.dto.CompressionPlanCloneRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.domain.port.CompressionPlanAuditPort;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.repository.CompressionPlanIdempotencyRepository;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.TargetQuant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/** 单节点 plan 适配与状态同步测试。 */
class CompressionPlanServiceTest {

    private final CompressionPlanRepository planRepository = mock(CompressionPlanRepository.class);
    private final CompressionJobRepository jobRepository = mock(CompressionJobRepository.class);
    private final CompressionPlanIdempotencyRepository idempotencyRepository =
            mock(CompressionPlanIdempotencyRepository.class);
    private final CompressionPlanAuditPort auditPort = mock(CompressionPlanAuditPort.class);
    private final CompressionPlanService service = new CompressionPlanService(
            planRepository, jobRepository, new ObjectMapper(), new CompressionPlanCompiler(),
            idempotencyRepository, auditPort, true);

    @Test
    void attachSingleStepCreatesPlanAndLinksJob() {
        CompressionJob job = job();
        when(planRepository.save(any())).thenAnswer((inv) -> withId((CompressionPlan) inv.getArgument(0), 10L));
        when(planRepository.saveStep(any())).thenAnswer((inv) -> withId((CompressionPlanStep) inv.getArgument(0), 11L));
        when(planRepository.saveRun(any())).thenAnswer((inv) -> withId((CompressionPlanRun) inv.getArgument(0), 12L));
        when(planRepository.saveStepRun(any())).thenAnswer((inv) -> withId((CompressionStepRun) inv.getArgument(0), 13L));

        service.attachSingleStep(job);

        assertEquals(10L, job.getPlanId());
        assertEquals(12L, job.getPlanRunId());
        assertEquals(13L, job.getPlanStepRunId());
        verify(jobRepository).update(job);
    }

    @Test
    void cloneCopiesDefinitionWithRevisionOne() {
        CompressionPlan source = new CompressionPlan(10L, 0L, "source", "succeeded", "canvas",
                null, null, null, "{\"sourceModelId\":1}", "hash", 3, null,
                OffsetDateTime.now(), OffsetDateTime.now());
        CompressionPlanStep step1 = new CompressionPlanStep(11L, 0L, 10L, "a", "TRANSFORM",
                "awq", "A", "{}", "{}", "{}", null);
        CompressionPlanStep step2 = new CompressionPlanStep(12L, 0L, 10L, "b", "REGISTER",
                null, "B", "{}", "{}", "{}", null);
        CompressionPlanEdge edge = new CompressionPlanEdge(13L, 0L, 10L, 11L, 12L, "always", null);
        when(planRepository.findById(0L, 10L)).thenReturn(Optional.of(source));
        when(planRepository.listSteps(0L, 10L)).thenReturn(java.util.List.of(step1, step2));
        when(planRepository.listEdges(0L, 10L)).thenReturn(java.util.List.of(edge));
        when(planRepository.save(any())).thenAnswer((inv) ->
                withId((CompressionPlan) inv.getArgument(0), 20L));
        when(planRepository.saveStep(any())).thenAnswer((inv) -> {
            CompressionPlanStep s = inv.getArgument(0);
            return new CompressionPlanStep(s.id() == null ? 21L : s.id(), s.tenantId(), s.planId(),
                    s.stepKey(), s.stepType(), s.subtype(), s.displayName(), s.paramsJson(),
                    s.inputsJson(), s.outputsSchema(), s.createdAt());
        });

        CompressionPlanService.PlanDetail cloned = service.clonePlan(10L,
                new CompressionPlanCloneRequest("copy", null, null, null));

        assertEquals("draft", cloned.plan().status());
        assertEquals(1, cloned.plan().revision());
        assertEquals("copy", cloned.plan().name());
        verify(planRepository, times(2)).saveStep(any());
        verify(planRepository).saveEdge(any());
    }

    @Test
    void createBindsDagInputsAndPersistsLayout() {
        when(planRepository.save(any())).thenAnswer((inv) -> withId((CompressionPlan) inv.getArgument(0), 10L));
        AtomicLong stepId = new AtomicLong(20L);
        when(planRepository.saveStep(any())).thenAnswer((inv) -> {
            CompressionPlanStep step = inv.getArgument(0);
            return withId(step, stepId.getAndIncrement());
        });
        when(planRepository.saveEdge(any())).thenAnswer((inv) -> inv.getArgument(0));
        CompressionPlanCreateRequest.Step register = new CompressionPlanCreateRequest.Step(
                "register", "REGISTER", null, "REGISTER", Map.of("sourceStepKey", "b"));
        CompressionPlanCreateRequest request = new CompressionPlanCreateRequest(
                "dag", "canvas", null, 1L, 2L,
                List.of(new CompressionPlanCreateRequest.Step("root", "TRANSFORM", "awq", "root", Map.of()),
                        new CompressionPlanCreateRequest.Step("a", "TRANSFORM", "gguf", "a", Map.of()),
                        new CompressionPlanCreateRequest.Step("b", "TRANSFORM", "gguf", "b", Map.of()),
                        register),
                List.of(new CompressionPlanCreateRequest.Edge("root", "a", "always"),
                        new CompressionPlanCreateRequest.Edge("root", "b", "always"),
                        new CompressionPlanCreateRequest.Edge("a", "register", "on_success"),
                        new CompressionPlanCreateRequest.Edge("b", "register", "on_success")),
                null, new ObjectMapper().createObjectNode().set("positions",
                        new ObjectMapper().createObjectNode().set("root",
                                new ObjectMapper().createObjectNode().put("x", 10).put("y", 20))));

        service.createPlan(request);

        ArgumentCaptor<CompressionPlanStep> steps = ArgumentCaptor.forClass(CompressionPlanStep.class);
        verify(planRepository, times(4)).saveStep(steps.capture());
        Map<String, CompressionPlanStep> byKey = steps.getAllValues().stream()
                .collect(java.util.stream.Collectors.toMap(CompressionPlanStep::stepKey, s -> s));
        assertTrue(byKey.get("a").inputsJson().contains("\"source\":\"root.checkpoint\""));
        assertTrue(byKey.get("b").inputsJson().contains("\"source\":\"root.checkpoint\""));
        assertTrue(byKey.get("register").inputsJson().contains("\"source\":\"b.checkpoint\""));
        assertTrue(byKey.get("register").inputsJson().contains("\"sourceStepKey\":\"b\""));
        ArgumentCaptor<String> layout = ArgumentCaptor.forClass(String.class);
        verify(planRepository).saveLayout(eq(0L), eq(10L), layout.capture());
        verify(auditPort).record(eq("plan.create"), eq(10L), any());
        assertTrue(layout.getValue().contains("\"root\""));
    }

    @Test
    void syncSuccessWritesArtifactAndTerminalStatus() {
        CompressionJob job = job();
        job.setPlanId(10L);
        job.setPlanRunId(12L);
        job.setPlanStepRunId(13L);
        job.setStatus(CompressStatus.SUCCEEDED);
        job.setOutputArtifactId(99L);
        job.setProgress(100);
        CompressionStepRun stepRun = new CompressionStepRun(13L, 0L, 12L, 11L, "running",
                0, 50, job.getId(), null, null, null, null, null, null);
        CompressionPlanRun run = new CompressionPlanRun(12L, 0L, 10L, "running", null,
                null, OffsetDateTime.now(), null, null, null);
        when(planRepository.findStepRun(0L, 13L)).thenReturn(Optional.of(stepRun));
        when(planRepository.latestRun(0L, 10L)).thenReturn(Optional.of(run));

        service.syncFromJob(job);

        ArgumentCaptor<CompressionStepRun> captor = ArgumentCaptor.forClass(CompressionStepRun.class);
        verify(planRepository).updateStepRun(captor.capture());
        assertTrue(captor.getValue().outputsJson().contains("99"));
        verify(planRepository).updateRun(any());
        verify(planRepository).updatePlanStatus(0L, 10L, "succeeded");
    }

    private static CompressionJob job() {
        CompressionJob job = new CompressionJob();
        job.setId(1L);
        job.setName("test");
        job.setMethod(CompressMethod.GPTQ);
        job.setTargetQuant(TargetQuant.INT4);
        job.setStatus(CompressStatus.QUEUED);
        job.setProgress(0);
        return job;
    }

    private static CompressionPlan withId(CompressionPlan p, Long id) {
        return new CompressionPlan(id, p.tenantId(), p.name(), p.status(), p.templateId(),
                p.profileRef(), p.profileSnapshot(), p.profileHash(), p.inputsJson(),
                p.planHash(), p.revision(), p.createdBy(), p.createdAt(), p.updatedAt());
    }

    private static CompressionPlanStep withId(CompressionPlanStep p, Long id) {
        return new CompressionPlanStep(id, p.tenantId(), p.planId(), p.stepKey(), p.stepType(),
                p.subtype(), p.displayName(), p.paramsJson(), p.inputsJson(),
                p.outputsSchema(), p.createdAt());
    }

    private static CompressionPlanRun withId(CompressionPlanRun p, Long id) {
        return new CompressionPlanRun(id, p.tenantId(), p.planId(), p.status(), p.profileHash(),
                p.triggeredBy(), p.startedAt(), p.finishedAt(), p.errorMessage(), p.createdAt());
    }

    private static CompressionStepRun withId(CompressionStepRun p, Long id) {
        return new CompressionStepRun(id, p.tenantId(), p.runId(), p.stepId(), p.status(),
                p.attempt(), p.progress(), p.jobId(), p.outputsJson(), p.metricsJson(),
                p.errorMessage(), p.startedAt(), p.finishedAt(), p.createdAt());
    }
}
