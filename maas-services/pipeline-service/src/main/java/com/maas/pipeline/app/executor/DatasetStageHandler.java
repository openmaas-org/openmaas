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
 * 数据集阶段：复用可用数据集，必要时导入和扫描。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class DatasetStageHandler implements PipelineStageHandler {

    private final PipelineResourceClient resourceClient;
    private final PipelineCommandClient commandClient;

    public DatasetStageHandler(PipelineResourceClient resourceClient,
                               PipelineCommandClient commandClient) {
        this.resourceClient = resourceClient;
        this.commandClient = commandClient;
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.DATASET;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        JsonNode dataset = resourceClient.dataset(run.getDatasetId());
        if (dataset == null) {
            throw new IllegalStateException("数据集不存在或不可访问");
        }
        String status = dataset.path("status").asText("");
        String scan = dataset.path("scanStatus").asText("");
        if ("available".equals(status) && ("ready".equals(scan) || "warn".equals(scan))) {
            return new StageResult("dataset", run.getDatasetId(), true, null);
        }
        if ("blocked".equals(scan)) {
            throw new IllegalStateException("数据集扫描被阻断");
        }
        if (!"available".equals(status)) {
            JsonNode importTask = commandClient.importDataset(run.getDatasetId());
            Long taskId = importTask == null ? null : importTask.path("id").asLong(0);
            if (taskId == null || taskId <= 0) {
                throw new IllegalStateException("无法创建数据集导入任务");
            }
            waitImport(taskId);
            dataset = resourceClient.dataset(run.getDatasetId());
            scan = dataset == null ? "" : dataset.path("scanStatus").asText("");
        }
        if (!"ready".equals(scan) && !"warn".equals(scan)) {
            JsonNode scanTask = commandClient.scanDataset(run.getDatasetId());
            Long taskId = scanTask == null ? null : scanTask.path("id").asLong(0);
            if (taskId == null || taskId <= 0) {
                throw new IllegalStateException("无法创建数据集扫描任务");
            }
            waitScan(taskId);
        }
        return new StageResult("dataset", run.getDatasetId(), false, null);
    }

    private void waitImport(Long taskId) {
        while (true) {
            JsonNode task = commandClient.importTask(taskId);
            String status = task == null ? "missing" : task.path("status").asText("");
            if ("succeeded".equals(status)) {
                return;
            }
            if ("failed".equals(status) || "cancelled".equals(status) || "abandoned".equals(status)
                    || "missing".equals(status)) {
                throw new IllegalStateException("数据集导入失败: " + (task == null ? "task missing"
                        : task.path("errorMessage").asText(status)));
            }
            sleep();
        }
    }

    private void waitScan(Long taskId) {
        while (true) {
            JsonNode task = commandClient.scanTask(taskId);
            String status = task == null ? "missing" : task.path("status").asText("");
            if ("succeeded".equals(status)) {
                return;
            }
            if ("failed".equals(status) || "missing".equals(status)) {
                throw new IllegalStateException("数据集扫描失败: " + (task == null ? "task missing"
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
            throw new IllegalStateException("数据集阶段等待被中断", ex);
        }
    }
}
