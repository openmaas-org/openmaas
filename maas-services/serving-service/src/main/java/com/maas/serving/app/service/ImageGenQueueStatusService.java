/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.adapter.web.dto.ImageGenQueueStatusResponse;
import com.maas.serving.adapter.web.dto.ImageGenWorkerView;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 图像生成队列状态：任务状态 + worker 槽位。
 *
 * <p>分层：app/service。worker 槽位来自 domain port，不直接依赖 WS adapter。</p>
 */
@Service
public class ImageGenQueueStatusService {

    private final ImageGenTaskService taskService;
    private final ImageGenWorkerCatalog workerCatalog;
    /** 条件图能力；测试兼容为 null。 */
    private ImageGenConditionService conditionService;

    public ImageGenQueueStatusService(ImageGenTaskService taskService,
                                      ImageGenWorkerCatalog workerCatalog) {
        this.taskService = taskService;
        this.workerCatalog = workerCatalog;
    }

    /** 注入条件图能力（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setConditionService(ImageGenConditionService conditionService) {
        this.conditionService = conditionService;
    }

    /** 当前租户可见的队列与 worker 状态。 */
    public ImageGenQueueStatusResponse status() {
        ImageGenQueueStatusResponse base = taskService.queueStatus();
        var slots = workerCatalog.list(TenantContext.getTenantId());
        int idle = (int) slots.stream().filter(slot -> !slot.busy()).count();
        int maxResolution = slots.stream().mapToInt(ImageGenWorkerCatalog.Slot::maxResolution)
                .max().orElse(0);
        boolean referenceSupported = slots.stream()
                .anyMatch(ImageGenWorkerCatalog.Slot::imageConditioning);
        return new ImageGenQueueStatusResponse(
                base.queued(), base.leased(), base.loading(), base.running(),
                base.postprocessing(), base.oldestQueuedSeconds(), base.maxQueueLen(),
                maxResolution, slots.size(), idle, slots.size() - idle,
                conditionService != null && conditionService.enabled() && referenceSupported,
                conditionService == null ? List.of() : conditionService.allowedModels());
    }

    /** 当前租户可见的 worker 驻留状态。 */
    public List<ImageGenWorkerView> workers() {
        return workerCatalog.list(TenantContext.getTenantId()).stream()
                .map(slot -> new ImageGenWorkerView(
                        slot.nodeId(), slot.busy(), slot.loadedBaseDigest() != null,
                        slot.loadedBaseDigest(), slot.maxResolution(), slot.loadedModelId(),
                        slot.loadedVramMb(), slot.peakVramMb(), slot.loadedAt(),
                        slot.lastUsedAt(), slot.idleTtlSeconds()))
                .toList();
    }
}
