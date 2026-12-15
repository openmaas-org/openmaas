/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.RegistryClient;
import com.maas.image.domain.repository.ImageArtifactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 镜像产物 GC：删除超过保留期的产物并通知仓库。 */
@Component
public class ImageGcScheduler {

    private static final Logger log = LoggerFactory.getLogger(ImageGcScheduler.class);

    private final ImageArtifactRepository artifactRepository;
    private final RegistryClient registryClient;
    private final int retentionDays;
    private final int keepLastPerRepo;
    private final boolean enabled;

    public ImageGcScheduler(ImageArtifactRepository artifactRepository, RegistryClient registryClient,
                            @Value("${maas.image.gc.retention-days:30}") int retentionDays,
                            @Value("${maas.image.gc.keep-last-per-repo:3}") int keepLastPerRepo,
                            @Value("${maas.image.gc.enabled:true}") boolean enabled) {
        this.artifactRepository = artifactRepository;
        this.registryClient = registryClient;
        this.retentionDays = retentionDays;
        this.keepLastPerRepo = Math.max(0, keepLastPerRepo);
        this.enabled = enabled;
    }

    /** 周期 GC（默认每日）。 */
    @Scheduled(fixedDelayString = "${maas.image.gc.interval-ms:86400000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        var expired = artifactRepository.findExpiredBefore(retentionDays);
        // “保留最近 N 版”：每个仓库最新 N 条受保护，超期也不删
        java.util.Set<Long> protect = computeProtected(artifactRepository.listSummaries(), keepLastPerRepo);
        int kept = 0;
        for (var a : expired) {
            if (protect.contains(a.id())) {
                kept++;
                log.debug("[IMAGE GC] keep (last {} per repo) artifact id={} repo={}", keepLastPerRepo, a.id(),
                        a.repository());
                continue;
            }
            // 仓库侧删除需去 host 前缀与 tag（repository 存的是完整引用）
            String repoPath = com.maas.image.app.support.ImageRefs.repositoryOf(a.repository());
            registryClient.deleteManifest(repoPath, a.digest());
            artifactRepository.delete(a.id());
            log.info("[IMAGE GC] removed artifact id={} repo={} digest={}", a.id(), repoPath, a.digest());
        }
        if (!expired.isEmpty()) {
            log.info("[IMAGE GC] removed {} expired artifact(s), kept {} (last {} per repo)", expired.size() - kept,
                    kept, keepLastPerRepo);
        }
    }
    /**
     * 计算受保护产物：每个仓库按构建时间倒序保留最新 N 条。
     *
     * @param all  全部产物
     * @param keepN 每仓库保留数量（≤0 表示不保护）
     * @return 受保护产物 ID 集合
     */
    static java.util.Set<Long> computeProtected(java.util.List<com.maas.image.domain.vo.ImageArtifactView> all,
                                                int keepN) {
        java.util.Set<Long> protect = new java.util.HashSet<>();
        if (keepN <= 0 || all == null) {
            return protect;
        }
        java.util.Map<String, java.util.List<com.maas.image.domain.vo.ImageArtifactView>> byRepo = new java.util.HashMap<>();
        for (var a : all) {
            byRepo.computeIfAbsent(a.repository() == null ? "" : a.repository(), k -> new java.util.ArrayList<>()).add(a);
        }
        for (var list : byRepo.values()) {
            list.sort((a, b) -> {
                var ta = a.builtAt();
                var tb = b.builtAt();
                if (ta == null && tb == null) {
                    return Long.compare(b.id(), a.id());
                }
                if (ta == null) {
                    return 1;
                }
                if (tb == null) {
                    return -1;
                }
                int c = tb.compareTo(ta);
                return c != 0 ? c : Long.compare(b.id(), a.id());
            });
            for (int i = 0; i < Math.min(keepN, list.size()); i++) {
                protect.add(list.get(i).id());
            }
        }
        return protect;
    }
}
