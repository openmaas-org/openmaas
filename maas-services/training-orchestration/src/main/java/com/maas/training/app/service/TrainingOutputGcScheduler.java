/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 失败/取消任务的 partial 输出回收（GC）。
 *
 * <p>分层：app。仅清理**未注册制品**（{@code outputArtifactId == null}）且结束时间早于保留期的
 * 失败/取消/放弃任务输出前缀；成功任务或其制品已注册的输出不清理。</p>
 */
@Component
public class TrainingOutputGcScheduler {

    private static final Logger log = LoggerFactory.getLogger(TrainingOutputGcScheduler.class);

    private final TrainingJobRepository jobRepository;
    private final MinioTemplate minioTemplate;
    private final String artifactBucket;
    private final String artifactPrefix;
    private final boolean enabled;
    private final int retentionDays;

    public TrainingOutputGcScheduler(TrainingJobRepository jobRepository,
                                     MinioTemplate minioTemplate,
                                     @Value("${maas.storage.artifact-bucket:maas-artifacts}") String artifactBucket,
                                     @Value("${maas.storage.artifact-prefix:training}") String artifactPrefix,
                                     @Value("${maas.training.output.gc-enabled:true}") boolean enabled,
                                     @Value("${maas.training.output.retention-days:7}") int retentionDays) {
        this.jobRepository = jobRepository;
        this.minioTemplate = minioTemplate;
        this.artifactBucket = artifactBucket;
        this.artifactPrefix = artifactPrefix;
        this.enabled = enabled;
        this.retentionDays = retentionDays;
    }

    /** 每日回收一次（首启延迟 5 分钟）。 */
    @Scheduled(initialDelayString = "${maas.training.output.gc-initial-delay-ms:300000}",
            fixedDelayString = "${maas.training.output.gc-interval-ms:86400000}")
    public void gc() {
        if (!enabled || retentionDays <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        int removed = 0;
        int jobs = 0;
        for (JobStatus status : List.of(JobStatus.FAILED, JobStatus.CANCELLED, JobStatus.ABANDONED)) {
            for (TrainingJob job : jobRepository.findByStatus(status)) {
                if (job.getOutputArtifactId() != null) {
                    continue;
                }
                if (job.getFinishedAt() == null || job.getFinishedAt().isAfter(cutoff)) {
                    continue;
                }
                int n = purgeOutput(job);
                if (n > 0) {
                    jobs++;
                    removed += n;
                }
            }
        }
        if (removed > 0) {
            log.info("[OUTPUT GC] removed {} object(s) from {} job(s) older than {}d",
                    removed, jobs, retentionDays);
        }
    }

    /** 删除某任务输出前缀下的全部对象，返回删除数量。 */
    private int purgeOutput(TrainingJob job) {
        String prefix = outputPrefix(job);
        int removed = 0;
        try {
            for (MinioTemplate.ObjectEntry e : minioTemplate.listObjects(artifactBucket, prefix)) {
                minioTemplate.remove(artifactBucket, e.objectKey());
                removed++;
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[OUTPUT GC] purge failed job={} prefix={}: {}", job.getId(), prefix, ex.getMessage());
        }
        return removed;
    }

    /** 输出前缀：{prefix}/tenant-{t}/{outputName|slug}[/{outputPath}]/。 */
    private String outputPrefix(TrainingJob job) {
        String name = job.getOutputName() == null || job.getOutputName().isBlank()
                ? slug(job.getName(), job.getId()) : job.getOutputName().trim();
        String sub = job.getOutputPath() == null || job.getOutputPath().isBlank()
                ? "" : "/" + job.getOutputPath().trim().replaceAll("^/+", "");
        return artifactPrefix + "/tenant-" + job.getTenantId() + "/" + name + sub + "/";
    }

    /** 语义化 slug：任务名（空格转 -），空则 job-<id>。 */
    private static String slug(String name, Long id) {
        if (name == null || name.isBlank()) {
            return "job-" + id;
        }
        return name.trim().replaceAll("\\s+", "-");
    }
}
