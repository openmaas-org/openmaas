/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.maas.pipeline.app.port.PipelineCommandClient;
import com.maas.pipeline.app.port.PipelineResourceClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStageEvent;
import com.maas.pipeline.domain.vo.PipelineEventType;
import com.maas.pipeline.infrastructure.rpc.PipelineCostPolicyClient;
import com.maas.pipeline.infrastructure.rpc.PipelineNotificationClient;
import com.maas.pipeline.domain.entity.PipelineBudget;
import com.maas.pipeline.domain.entity.PipelineCostCenter;
import com.maas.pipeline.domain.repository.PipelineCostCenterRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线实际成本估算。
 *
 * <p>分层：app。按运行时长 × GPU 小时单价写入 costActualJson；单价由平台配置。</p>
 */
@Service
public class PipelineCostService {

    private final ObjectMapper objectMapper;
    private final PipelineCostPolicyClient policyClient;
    private final PipelineCommandClient commandClient;
    private final PipelineResourceClient resourceClient;
    private final PipelineNotificationClient notificationClient;
    private final PipelineCostCenterRepository costCenterRepository;
    private final PipelineEventService eventService;
    private final double gpuHourlyCny;

    public PipelineCostService(ObjectMapper objectMapper,
                               PipelineCostPolicyClient policyClient,
                               PipelineCommandClient commandClient,
                               PipelineResourceClient resourceClient,
                               PipelineNotificationClient notificationClient,
                               PipelineCostCenterRepository costCenterRepository,
                               PipelineEventService eventService,
                               @Value("${maas.pipeline.cost.gpu-hourly-cny:0}") double gpuHourlyCny) {
        this.objectMapper = objectMapper;
        this.policyClient = policyClient;
        this.commandClient = commandClient;
        this.resourceClient = resourceClient;
        this.notificationClient = notificationClient;
        this.costCenterRepository = costCenterRepository;
        this.eventService = eventService;
        this.gpuHourlyCny = Math.max(0, gpuHourlyCny);
    }

    /** 回写实际成本。 */
    public void applyActual(PipelineRun run) {
        applyActual(run, true);
    }

    /** 回写实际成本；notify=false 用于历史数据惰性修复。 */
    public void applyActual(PipelineRun run, boolean notify) {
        if (run.getStartedAt() == null) {
            return;
        }
        OffsetDateTime end = run.getFinishedAt() == null ? OffsetDateTime.now() : run.getFinishedAt();
        long wallClockMs = Math.max(0, Duration.between(run.getStartedAt(), end).toMillis());
        long durationMs = activeDurationMs(run, end);
        if (durationMs <= 0) {
            durationMs = wallClockMs;
        }
        double hours = durationMs / 3600000.0;
        Double managedPrice = policyClient.gpuHourlyCny(run.getTenantId());
        Double managedShare = policyClient.gpuShareFactor(run.getTenantId());
        double price = managedPrice == null ? gpuHourlyCny : Math.max(0, managedPrice);
        double share = managedShare == null ? 1 : Math.max(0, managedShare);
        double trainingCny = Math.round(hours * price * share * 100.0) / 100.0;

        double tokenPrice = value(policyClient.tokenPer1kCny(run.getTenantId()));
        long completionTokens = completionTokens(run);
        double inferenceCny = Math.round(completionTokens / 1000.0 * tokenPrice * 10000.0) / 10000.0;
        double storagePrice = value(policyClient.storageGbMonthCny(run.getTenantId()));
        double storageShare = policyClient.storageShareFactor(run.getTenantId()) == null
                ? 1 : Math.max(0, policyClient.storageShareFactor(run.getTenantId()));
        int retentionDays = policyClient.storageRetentionDays(run.getTenantId()) == null
                ? 30 : policyClient.storageRetentionDays(run.getTenantId());
        long artifactBytes = artifactBytes(run);
        double storageMonthlyCny = artifactBytes / 1e9 * storagePrice * storageShare;
        double storageAllocatedCny = storageMonthlyCny / 30 * retentionDays;
        double totalCny = trainingCny + inferenceCny + storageAllocatedCny;

        Map<String, Object> cost = new LinkedHashMap<>();
        cost.put("durationMs", durationMs);
        cost.put("wallClockMs", wallClockMs);
        cost.put("activeDurationMs", durationMs);
        cost.put("billableDurationMs", durationMs);
        cost.put("billableSource", durationMs == wallClockMs ? "wall-clock-fallback" : "stage-events");
        cost.put("gpuHourlyCny", price);
        cost.put("gpuShareFactor", share);
        cost.put("trainingCny", trainingCny);
        cost.put("tokenPer1kCny", tokenPrice);
        cost.put("completionTokens", completionTokens);
        cost.put("inferenceCny", inferenceCny);
        cost.put("storageGbMonthCny", storagePrice);
        cost.put("storageShareFactor", storageShare);
        cost.put("storageRetentionDays", retentionDays);
        cost.put("storageAllocatedCny", Math.round(storageAllocatedCny * 10000.0) / 10000.0);
        cost.put("departmentId", run.getDepartmentId());
        cost.put("projectId", run.getProjectId());
        cost.put("totalCny", Math.round(totalCny * 100.0) / 100.0);
        cost.put("source", managedPrice == null ? "env-duration" : "managed-policy-duration");
        try {
            run.setCostActualJson(objectMapper.writeValueAsString(cost));
        } catch (Exception ex) {  // noqa: BLE001
            run.setCostActualJson(null);
        }
        Double budget = run.getProjectId() == null ? null
                : projectBudget(run).orElse(null);
        if (budget == null) {
            budget = policyClient.budgetCny(run.getTenantId());
        }
        if (notify && budget != null && budget > 0 && totalCny > budget) {
            notificationClient.budgetExceeded(run, Math.round(totalCny * 100.0) / 100.0, budget);
        }
    }

    private java.util.Optional<Double> projectBudget(PipelineRun run) {
        try {
            Long projectId = Long.parseLong(run.getProjectId());
            String month = java.time.YearMonth.now().toString();
            java.util.Optional<Double> project = costCenterRepository.findBudget(projectId, month)
                    .map(PipelineBudget::getAmountCny)
                    .map(java.math.BigDecimal::doubleValue);
            if (project.isPresent()) {
                return project;
            }
            // 项目无独立预算时，向上查找部门预算。
            return costCenterRepository.findCenter(projectId)
                    .map(PipelineCostCenter::getParentId)
                    .flatMap(parent -> costCenterRepository.findBudget(parent, month))
                    .map(PipelineBudget::getAmountCny)
                    .map(java.math.BigDecimal::doubleValue);
        } catch (NumberFormatException ex) {
            return java.util.Optional.empty();
        }
    }

    /**
     * 有效执行时长：按 STAGE_STARTED → STAGE_SUCCEEDED/FAILED/CANCELLED 事件累计，
     * 排除排队、重试间隔和人工等待时间。
     */
    private long activeDurationMs(PipelineRun run, OffsetDateTime end) {
        List<PipelineStageEvent> events = eventService.listAfter(run.getRunId(), 0, 500);
        Map<String, OffsetDateTime> running = new HashMap<>();
        long total = 0;
        for (PipelineStageEvent event : events) {
            if (event.getStageKey() == null || event.getStageKey().isBlank()) {
                continue;
            }
            if (event.getType() == PipelineEventType.STAGE_STARTED) {
                running.put(event.getStageKey(), event.getCreatedAt());
            } else if (event.getType() == PipelineEventType.STAGE_SUCCEEDED
                    || event.getType() == PipelineEventType.STAGE_FAILED
                    || event.getType() == PipelineEventType.STAGE_CANCELLED) {
                OffsetDateTime start = running.remove(event.getStageKey());
                if (start != null && event.getCreatedAt() != null) {
                    total += Math.max(0, Duration.between(start, event.getCreatedAt()).toMillis());
                }
            }
        }
        for (OffsetDateTime start : running.values()) {
            if (start != null) {
                total += Math.max(0, Duration.between(start, end).toMillis());
            }
        }
        return total;
    }

    private static double value(Double value) {
        return value == null ? 0 : Math.max(0, value);
    }

    private long completionTokens(PipelineRun run) {
        if (run.getEndpointId() == null) {
            return 0;
        }
        JsonNode stats = commandClient.inferenceStats(run.getEndpointId());
        return stats == null ? 0 : stats.path("completionTokens").asLong(0);
    }

    private long artifactBytes(PipelineRun run) {
        if (run.getArtifactId() == null) {
            return 0;
        }
        JsonNode artifact = resourceClient.artifact(run.getArtifactId());
        return artifact == null ? 0 : artifact.path("sizeBytes").asLong(0);
    }
}
