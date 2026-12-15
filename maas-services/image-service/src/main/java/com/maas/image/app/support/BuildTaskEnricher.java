/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageSpecRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 构建任务展示增强（best-effort）：规约名 / 基础镜像引用 + 记录 ID（供列表热点链接）。
 *
 * <p>批量方法对 specId 与 baseImage 引用做去重缓存，避免 N+1；任何解析失败均降级为 null。</p>
 */
@Component
public class BuildTaskEnricher {

    private static final Logger log = LoggerFactory.getLogger(BuildTaskEnricher.class);

    private final ImageSpecRepository specRepository;
    private final BaseImageRepository baseImageRepository;
    private final ObjectMapper objectMapper;

    public BuildTaskEnricher(ImageSpecRepository specRepository, BaseImageRepository baseImageRepository,
                             ObjectMapper objectMapper) {
        this.specRepository = specRepository;
        this.baseImageRepository = baseImageRepository;
        this.objectMapper = objectMapper;
    }

    /** 单条增强字段。 */
    public record Extra(String specName, String baseImage, Long baseImageId) {
    }

    /** 批量增强：返回 taskId → Extra。 */
    public Map<Long, Extra> enrich(List<BuildTask> tasks) {
        Map<Long, Extra> out = new HashMap<>();
        if (tasks == null || tasks.isEmpty()) {
            return out;
        }
        Map<Long, String> specNames = new HashMap<>();
        Map<String, Long> baseIds = new HashMap<>();
        for (BuildTask t : tasks) {
            String specName = t.getSpecId() == null ? null : specName(specNames, t.getSpecId());
            String baseImage = extractBaseImage(t.getSpecJson());
            Long baseId = baseImage == null ? null : baseId(baseIds, baseImage);
            out.put(t.getId(), new Extra(specName, baseImage, baseId));
        }
        return out;
    }

    /** 单条增强。 */
    public Extra enrich(BuildTask t) {
        if (t == null) {
            return new Extra(null, null, null);
        }
        String specName = t.getSpecId() == null ? null
                : specRepository.findById(t.getSpecId()).map(s -> s.getName()).orElse(null);
        String baseImage = extractBaseImage(t.getSpecJson());
        return new Extra(specName, baseImage, baseImage == null ? null : resolveBaseId(baseImage));
    }

    private String specName(Map<Long, String> cache, Long specId) {
        if (cache.containsKey(specId)) {
            return cache.get(specId);
        }
        String name = specRepository.findById(specId).map(s -> s.getName()).orElse(null);
        cache.put(specId, name);
        return name;
    }

    private Long baseId(Map<String, Long> cache, String baseImage) {
        if (cache.containsKey(baseImage)) {
            return cache.get(baseImage);
        }
        Long id = resolveBaseId(baseImage);
        cache.put(baseImage, id);
        return id;
    }

    /** 从 spec_json 提取 baseImage（兼容外层包裹 spec）。 */
    private String extractBaseImage(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(specJson);
            JsonNode spec = root.has("spec") ? root.path("spec") : root;
            JsonNode node = spec.path("baseImage");
            return node.isTextual() && !node.asText().isBlank() ? node.asText() : null;
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 解析 baseImage 引用 → base_image 记录 ID（去 tag；带 host 时回退去 host 再查）。 */
    private Long resolveBaseId(String ref) {
        try {
            int slash = ref.lastIndexOf('/');
            int colon = ref.lastIndexOf(':');
            String tag = colon > slash ? ref.substring(colon + 1) : "latest";
            String repo = colon > slash ? ref.substring(0, colon) : ref;
            var hit = baseImageRepository.findByRepositoryAndTag(repo, tag);
            if (hit.isEmpty() && repo.contains("/")) {
                String first = repo.substring(0, repo.indexOf('/'));
                if (first.contains(".") || first.contains(":") || "localhost".equals(first)) {
                    hit = baseImageRepository.findByRepositoryAndTag(repo.substring(repo.indexOf('/') + 1), tag);
                }
            }
            return hit.map(b -> b.id()).orElse(null);
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[IMAGE BUILD] base image resolve failed ref={}: {}", ref, ex.getMessage());
            return null;
        }
    }
}
