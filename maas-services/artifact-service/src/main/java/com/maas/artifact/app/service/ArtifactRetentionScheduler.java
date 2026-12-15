/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.service;

import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 训练制品保留策略：不再硬删除，改为提交 7 天缓冲清理请求。
 *
 * <p>分层：app/service。复用 {@link ArtifactCleanupService} 的引用检查、软删除与到期物理删除。</p>
 */
@Component
public class ArtifactRetentionScheduler {

    private static final Logger log = LoggerFactory.getLogger(ArtifactRetentionScheduler.class);

    private final ModelArtifactRepository artifactRepository;
    private final ArtifactCleanupService cleanupService;
    private final boolean enabled;
    private final int retentionDays;

    public ArtifactRetentionScheduler(ModelArtifactRepository artifactRepository,
                                      ArtifactCleanupService cleanupService,
                                      @Value("${maas.artifact.retention.enabled:true}") boolean enabled,
                                      @Value("${maas.artifact.retention.days:30}") int retentionDays) {
        this.artifactRepository = artifactRepository;
        this.cleanupService = cleanupService;
        this.enabled = enabled;
        this.retentionDays = Math.max(1, retentionDays);
    }

    /** 每日扫描一次，首启延迟 10 分钟；仅提交清理请求。 */
    @Scheduled(initialDelayString = "${maas.artifact.retention.initial-delay-ms:600000}",
            fixedDelayString = "${maas.artifact.retention.scan-interval-ms:86400000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<ModelArtifact> candidates = artifactRepository.findTrainingRetentionCandidates(cutoff);
        int requested = 0;
        int skipped = 0;
        for (ModelArtifact artifact : candidates) {
            try {
                cleanupService.request(artifact.getId(), "retention policy " + retentionDays + "d");
                requested++;
            } catch (Exception ex) {
                skipped++;
                log.debug("[ARTIFACT RETENTION] skip id={} name={}: {}",
                        artifact.getId(), artifact.getName(), ex.getMessage());
            }
        }
        log.info("[ARTIFACT RETENTION] cutoff={} candidates={} requested={} skipped={}",
                cutoff, candidates.size(), requested, skipped);
    }
}
