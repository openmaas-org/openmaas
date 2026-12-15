/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.List;

/** 压缩方案只读详情。 */
public record CompressionPlanDetailResponse(
        Plan plan,
        List<Step> steps,
        List<Edge> edges,
        Run run,
        List<StepRun> stepRuns) {

    public record Plan(Long id, String name, String status, String templateId, String profileRef,
                       JsonNode inputs, String planHash, Integer revision, JsonNode layout,
                       OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    public record Step(Long id, String stepKey, String stepType, String subtype,
                       String displayName, JsonNode params, JsonNode inputs,
                       JsonNode outputsSchema) {
    }

    public record Run(Long id, String status, OffsetDateTime startedAt,
                      OffsetDateTime finishedAt, String errorMessage) {
    }

    public record Edge(Long id, Long fromStepId, Long toStepId, String condition) {
    }

    public record StepRun(Long id, Long stepId, String status, Integer attempt,
                          Integer progress, Long jobId, JsonNode outputs, JsonNode metrics,
                          String errorMessage, OffsetDateTime startedAt,
                          OffsetDateTime finishedAt) {
    }
}
