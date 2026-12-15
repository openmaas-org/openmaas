/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.pipeline.app.port.PipelineCommandClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import org.springframework.stereotype.Component;

/**
 * 制品阶段：按训练任务精确查找并回写 artifactId。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class ArtifactStageHandler implements PipelineStageHandler {

    private final PipelineCommandClient commandClient;

    public ArtifactStageHandler(PipelineCommandClient commandClient) {
        this.commandClient = commandClient;
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.ARTIFACT;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        if (run.getArtifactId() != null) {
            return new StageResult("artifact", run.getArtifactId(), true, null);
        }
        JsonNode job = commandClient.trainingByName(trainingName(run));
        if (job == null || job.path("id").asLong(0) <= 0) {
            throw new IllegalStateException("找不到训练任务，无法关联制品");
        }
        long jobId = job.path("id").asLong();
        for (int i = 0; i < 40; i++) {
            JsonNode page = commandClient.artifactsBySourceJob(jobId);
            JsonNode records = page == null ? null : page.path("records");
            if (records != null && records.isArray()) {
                for (JsonNode artifact : records) {
                    if ("training".equals(artifact.path("sourceType").asText())
                            && !"deleted".equals(artifact.path("status").asText())) {
                        long artifactId = artifact.path("id").asLong();
                        run.setArtifactId(artifactId);
                        return new StageResult("artifact", artifactId, false, null);
                    }
                }
            }
            sleep();
        }
        throw new IllegalStateException("训练成功但未找到制品");
    }

    private static String trainingName(PipelineRun run) {
        String raw = "pipe-" + run.getRunId() + "-train";
        return raw.length() <= 128 ? raw : raw.substring(0, 128);
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("制品等待被中断", ex);
        }
    }
}
