/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.RegistryClient;
import com.maas.image.app.support.ImageRefs;
import com.maas.image.domain.repository.ImageArtifactRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 失效/重复产物清理（维护）：产物 tag 已变更或摘要不可寻址时，逻辑删除并保留轻量审计日志。
 *
 * <p>分层：app。判定：以 tag 解析 registry 当前摘要——为空=stale（不可寻址）；与产物 digest 不同=duplicate/stale。</p>
 */
@Service
public class ArtifactCleanupService {

    private static final Logger log = LoggerFactory.getLogger(ArtifactCleanupService.class);

    private final ImageArtifactRepository artifactRepository;
    private final RegistryClient registryClient;

    public ArtifactCleanupService(ImageArtifactRepository artifactRepository, RegistryClient registryClient) {
        this.artifactRepository = artifactRepository;
        this.registryClient = registryClient;
    }

    /** 清理。 */
    public Map<String, Object> cleanup(boolean dryRun, int max) {
        int cap = max <= 0 ? 500 : max;
        List<Map<String, Object>> stale = new ArrayList<>();
        List<Map<String, Object>> dup = new ArrayList<>();
        List<Map<String, Object>> keep = new ArrayList<>();
        var allArtifacts = artifactRepository.listSummaries();
        // (repository|tag) -> 该 tag 下已存在的摘要集合（用于确认“当前摘要已有持有者”）
        java.util.Map<String, java.util.Set<String>> digestsByKey = new java.util.HashMap<>();
        for (var a : allArtifacts) {
            String tag = a.tag() == null || a.tag().isBlank() ? "latest" : a.tag();
            digestsByKey.computeIfAbsent(a.repository() + "|" + tag, k -> new java.util.HashSet<>())
                    .add(a.digest());
        }
        for (var a : allArtifacts) {
            String repoPath = ImageRefs.repositoryOf(a.repository());
            String tag = a.tag() == null || a.tag().isBlank() ? "latest" : a.tag();
            String resolved = registryClient.resolveDigest(repoPath, tag).orElse(null);
            if (resolved == null) {
                stale.add(item(a.id(), a.repository(), tag, a.digest(), "stale-unresolvable"));
            } else if (resolved.equals(a.digest())) {
                // 与当前 tag 摘要一致：保留
                continue;
            } else {
                java.util.Set<String> set = digestsByKey.getOrDefault(a.repository() + "|" + tag, java.util.Set.of());
                if (set.contains(resolved)) {
                    // 当前摘要已有持有者 -> 本记录为被取代的重复项，可删
                    dup.add(item(a.id(), a.repository(), tag, a.digest(), "duplicate-superseded"));
                } else {
                    // 摘要不匹配且无替代者：保留（避免丢失 registry 索引），仅报告
                    keep.add(item(a.id(), a.repository(), tag, a.digest(), "mismatch-no-replacement"));
                }
            }
        }
        List<Map<String, Object>> all = new ArrayList<>(stale);
        all.addAll(dup);
        int deleted = 0;
        for (Map<String, Object> it : all) {
            if (deleted >= cap) {
                break;
            }
            Long id = (Long) it.get("id");
            if (!dryRun) {
                try {
                    artifactRepository.delete(id);
                    deleted++;
                    log.warn("[IMAGE CLEANUP] delete artifact id={} reason={} repo={} tag={} digest={}", id,
                            it.get("reason"), it.get("repository"), it.get("tag"), it.get("digest"));
                } catch (Exception ex) {  // noqa: BLE001
                    log.warn("[IMAGE CLEANUP] delete failed id={}: {}", id, ex.getMessage());
                }
            } else {
                deleted++;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dryRun", dryRun);
        out.put("scanned", artifactRepository.listSummaries().size());
        out.put("stale", stale.size());
        out.put("duplicate", dup.size());
        out.put("removed", deleted);
        out.put("keptMismatch", keep.size());
        out.put("kept", keep);
        out.put("items", all.size() > 100 ? all.subList(0, 100) : all);
        return out;
    }

    private static Map<String, Object> item(Long id, String repository, String tag, String digest, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("repository", repository);
        m.put("tag", tag);
        m.put("digest", digest);
        m.put("reason", reason);
        return m;
    }
}
