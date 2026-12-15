/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.pipeline.app.port.PipelineCommandClient;
import com.maas.pipeline.app.port.PipelineResourceClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import org.springframework.stereotype.Component;

/**
 * 基座模型阶段：复用可用基座或触发拉取。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class BaseModelStageHandler implements PipelineStageHandler {

    private final PipelineResourceClient resourceClient;
    private final PipelineCommandClient commandClient;

    public BaseModelStageHandler(PipelineResourceClient resourceClient,
                                 PipelineCommandClient commandClient) {
        this.resourceClient = resourceClient;
        this.commandClient = commandClient;
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.BASE_MODEL;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        JsonNode base = resourceClient.baseModel(run.getBaseModelId());
        if (base == null) {
            throw new IllegalStateException("基座不存在或不可访问");
        }
        if ("available".equals(base.path("status").asText())) {
            return new StageResult("base_model", run.getBaseModelId(), true, null);
        }
        Long taskId = activePullTask(base);
        if (taskId == null) {
            JsonNode task = commandClient.pullBaseModel(run.getBaseModelId());
            taskId = task == null ? null : task.path("taskId").asLong(task.path("id").asLong(0));
        }
        if (taskId == null || taskId <= 0) {
            throw new IllegalStateException("无法创建基座拉取任务");
        }
        waitPull(taskId);
        return new StageResult("base_model", run.getBaseModelId(), false, null);
    }

    private Long activePullTask(JsonNode base) {
        JsonNode latest = base.path("latestPullTask");
        String status = latest.path("status").asText("");
        if (latest.hasNonNull("taskId")
                && ("pending".equals(status) || "running".equals(status) || "paused".equals(status))) {
            return latest.path("taskId").asLong();
        }
        return null;
    }

    private void waitPull(Long taskId) {
        while (true) {
            JsonNode task = commandClient.pullTask(taskId);
            String status = task == null ? "missing" : task.path("status").asText("");
            if ("succeeded".equals(status)) {
                return;
            }
            if ("failed".equals(status) || "cancelled".equals(status) || "missing".equals(status)) {
                throw new IllegalStateException("基座拉取失败: " + (task == null ? "task missing"
                        : task.path("errorMessage").asText(status)));
            }
            sleep();
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("基座拉取等待被中断", ex);
        }
    }
}
