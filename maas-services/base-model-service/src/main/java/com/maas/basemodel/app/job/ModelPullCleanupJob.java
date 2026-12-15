/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.job;

import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 基模拉取任务保留清理：清理超过保留天数或超过每模型保留条数的终态任务（逻辑删除）。
 *
 * <p>仅处理 succeeded/failed/cancelled，不触碰 pending/running。</p>
 */
@Component
public class ModelPullCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(ModelPullCleanupJob.class);

    private final ModelPullTaskRepository repository;
    private final int retentionDays;
    private final int retentionCount;
    private final boolean enabled;

    public ModelPullCleanupJob(ModelPullTaskRepository repository,
                               @Value("${maas.model.pull.retention-days:30}") int retentionDays,
                               @Value("${maas.model.pull.retention-count:20}") int retentionCount,
                               @Value("${maas.model.pull.cleanup-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.retentionDays = retentionDays;
        this.retentionCount = retentionCount;
        this.enabled = enabled;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.model.pull.cleanup-ms:3600000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        int deleted = cleanupByAge();
        deleted += cleanupByCount();
        if (deleted > 0) {
            log.info("[MODEL PULL CLEANUP] removed {} terminal task(s)", deleted);
        }
    }

    private int cleanupByAge() {
        if (retentionDays <= 0) {
            return 0;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<ModelPullTask> expired = repository.listTerminalBefore(cutoff, 1000);
        return repository.logicDeleteByIds(expired.stream().map(ModelPullTask::getId).toList());
    }

    private int cleanupByCount() {
        if (retentionCount <= 0) {
            return 0;
        }
        List<Long> ids = new ArrayList<>();
        for (Long baseModelId : repository.listDistinctBaseModelIds()) {
            List<ModelPullTask> tasks = repository.listTerminalByModel(baseModelId, 0);
            if (tasks.size() > retentionCount) {
                tasks.subList(retentionCount, tasks.size()).forEach(t -> ids.add(t.getId()));
            }
        }
        return repository.logicDeleteByIds(ids);
    }
}
