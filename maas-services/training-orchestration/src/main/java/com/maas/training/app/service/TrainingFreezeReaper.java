/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.infrastructure.rpc.NodeJobClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 冻结超时回收：冻结超过 TTL 的容器化任务自动「保存并停止」，释放 CPU/GPU 资源。
 *
 * <p>分层：app。暂停模式记录在 training_job.pause_mode；仅处理 freeze。</p>
 */
@Component
public class TrainingFreezeReaper {

    private static final Logger log = LoggerFactory.getLogger(TrainingFreezeReaper.class);

    private final TrainingJobRepository jobRepository;
    private final NodeJobClient nodeJobClient;
    private final long ttlSeconds;

    public TrainingFreezeReaper(TrainingJobRepository jobRepository, NodeJobClient nodeJobClient,
                                @Value("${maas.training.freeze-ttl-seconds:600}") long ttlSeconds) {
        this.jobRepository = jobRepository;
        this.nodeJobClient = nodeJobClient;
        this.ttlSeconds = ttlSeconds;
    }

    /** 周期扫描：冻结超时 → 保存并停止（转为 checkpoint 模式，等待用户恢复）。 */
    @Scheduled(fixedDelayString = "${maas.training.freeze-ttl-scan-ms:60000}")
    public void reap() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(ttlSeconds);
        for (TrainingJob job : jobRepository.findByStatus(JobStatus.PAUSED)) {
            if (!"freeze".equalsIgnoreCase(job.getPauseMode())) {
                continue;
            }
            if (job.getUpdatedAt() != null && job.getUpdatedAt().isAfter(cutoff)) {
                continue;
            }
            String nodeId = job.getEngineJobId();
            if (nodeId == null || nodeId.isBlank()) {
                continue;
            }
            try {
                nodeJobClient.cancel(job.getId(), nodeId);   // SIGTERM → 运行时保存检查点并退出
                job.setPauseMode("checkpoint");
                job.setCheckpointPath("latest");
                jobRepository.update(job);
                log.info("[FREEZE TTL] job={} 冻结超时（{}s）→ 保存并释放资源", job.getId(), ttlSeconds);
            } catch (Exception ex) {  // noqa: BLE001 - 单任务失败不影响其他
                log.warn("[FREEZE TTL] job={} 转换失败: {}", job.getId(), ex.getMessage());
            }
        }
    }
}
