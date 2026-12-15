/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ModelServiceAuditPort;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 图片生成任务终态结算：GPU 秒额度 + 体验审计。
 *
 * <p>分层：app/service。任务终态由状态机负责；本服务只做治理记账，失败不阻断状态迁移。</p>
 */
@Service
public class ImageGenTaskSettlementService {

    private final ConsoleQuotaService quotaService;
    private final ModelServiceAuditPort auditClient;

    public ImageGenTaskSettlementService(ConsoleQuotaService quotaService,
                                         ModelServiceAuditPort auditClient) {
        this.quotaService = quotaService;
        this.auditClient = auditClient;
    }

    /**
     * 结算一个终态任务。
     *
     * @param task   任务
     * @param action 审计动作（imagegen.complete/fail/cancel）
     */
    public void settle(ImageGenTask task, String action) {
        if (task == null) {
            return;
        }
        long seconds = durationSeconds(task);
        quotaService.addGpuSeconds(task.getTenantId(), task.getCreatedBy(), seconds);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("taskId", task.getId());
        detail.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        detail.put("modelId", task.getModelId());
        detail.put("durationSeconds", seconds);
        detail.put("width", task.getWidth());
        detail.put("height", task.getHeight());
        detail.put("steps", task.getSteps());
        detail.put("promptChars", task.getPrompt() == null ? 0 : task.getPrompt().length());
        auditClient.recordForUser(task.getTenantId(), task.getCreatedBy(), task.getCreatedByName(),
                action, "model-service", String.valueOf(task.getId()), detail);
    }

    private static long durationSeconds(ImageGenTask task) {
        OffsetDateTime start = task.getStartedAt();
        OffsetDateTime end = task.getFinishedAt();
        if (start == null || end == null) {
            return 0L;
        }
        return Math.max(0L, Duration.between(start, end).getSeconds());
    }
}
