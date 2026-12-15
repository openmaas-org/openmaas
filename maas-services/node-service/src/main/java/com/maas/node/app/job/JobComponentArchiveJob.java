/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.job;

import com.maas.node.app.service.NodeComponentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 作业容器记录归档：隐藏超过保留时间的终态/未知作业记录。
 *
 * <p>分层：app/job。只处理 job 形态，不删除训练任务/制品。</p>
 */
@Component
public class JobComponentArchiveJob {

    private final NodeComponentService componentService;
    private final int retentionHours;
    private final int batch;

    public JobComponentArchiveJob(
            NodeComponentService componentService,
            @Value("${maas.node.job-retention-hours:24}") int retentionHours,
            @Value("${maas.node.job-archive-batch:200}") int batch) {
        this.componentService = componentService;
        this.retentionHours = Math.max(1, retentionHours);
        this.batch = Math.max(1, batch);
    }

    /** 周期归档，避免历史作业记录持续污染组件列表。 */
    @Scheduled(initialDelayString = "${maas.node.job-archive-initial-ms:60000}",
            fixedDelayString = "${maas.node.job-archive-interval-ms:3600000}")
    public void archive() {
        try {
            componentService.archiveExpiredJobs(retentionHours, batch);
        } catch (Exception ignored) {
            // 后台归档失败不拖垮服务；service 记录异常
        }
    }
}
