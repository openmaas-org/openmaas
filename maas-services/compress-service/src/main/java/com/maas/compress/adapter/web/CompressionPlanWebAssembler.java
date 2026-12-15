/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.compress.adapter.web.dto.CompressionPlanDetailResponse;
import com.maas.compress.app.service.CompressionPlanService;

/** 压缩方案 Web 装配器。 */
public final class CompressionPlanWebAssembler {

    private CompressionPlanWebAssembler() {
    }

    /** 领域详情 → 只读响应。 */
    public static CompressionPlanDetailResponse toResponse(
            CompressionPlanService.PlanDetail detail, ObjectMapper mapper) {
        var plan = detail.plan();
        var responsePlan = new CompressionPlanDetailResponse.Plan(plan.id(), plan.name(),
                plan.status(), plan.templateId(), plan.profileRef(), json(mapper, plan.inputsJson()),
                plan.planHash(), plan.revision(), json(mapper, detail.layoutJson()),
                plan.createdAt(), plan.updatedAt());
        var steps = detail.steps().stream().map(step ->
                new CompressionPlanDetailResponse.Step(step.id(), step.stepKey(), step.stepType(),
                        step.subtype(), step.displayName(), json(mapper, step.paramsJson()),
                        json(mapper, step.inputsJson()), json(mapper, step.outputsSchema()))).toList();
        var edges = detail.edges().stream().map(edge ->
                new CompressionPlanDetailResponse.Edge(edge.id(), edge.fromStepId(),
                        edge.toStepId(), edge.condition())).toList();
        var run = detail.run() == null ? null : new CompressionPlanDetailResponse.Run(
                detail.run().id(), detail.run().status(), detail.run().startedAt(),
                detail.run().finishedAt(), detail.run().errorMessage());
        var stepRuns = detail.stepRuns().stream().map(stepRun ->
                new CompressionPlanDetailResponse.StepRun(stepRun.id(), stepRun.stepId(),
                        stepRun.status(), stepRun.attempt(), stepRun.progress(), stepRun.jobId(),
                        json(mapper, stepRun.outputsJson()), json(mapper, stepRun.metricsJson()),
                        stepRun.errorMessage(), stepRun.startedAt(), stepRun.finishedAt())).toList();
        return new CompressionPlanDetailResponse(responsePlan, steps, edges, run, stepRuns);
    }

    private static JsonNode json(ObjectMapper mapper, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(value);
        } catch (Exception ex) {
            return null;
        }
    }
}
