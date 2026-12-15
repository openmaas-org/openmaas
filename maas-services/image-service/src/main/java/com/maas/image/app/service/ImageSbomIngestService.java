/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.support.ComponentClassifier;
import com.maas.image.app.support.ComponentTagRules;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageFeature;
import com.maas.image.domain.vo.ImageProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** SBOM 入库：解析构件 → 分类 → 抽取特征（构建/拉取/扫描共用）。 */
@Service
public class ImageSbomIngestService {

    private static final Logger log = LoggerFactory.getLogger(ImageSbomIngestService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ImageProfileRepository profileRepository;
    private final ComponentTagRules tagRules;
    private final BaseImageRepository baseImageRepository;

    public ImageSbomIngestService(ImageProfileRepository profileRepository, ComponentTagRules tagRules,
                                  BaseImageRepository baseImageRepository) {
        this.profileRepository = profileRepository;
        this.tagRules = tagRules;
        this.baseImageRepository = baseImageRepository;
    }

    /**
     * 解析 SBOM 并写入构件/特征（若档案存在）。
     *
     * @param subjectType base/artifact
     * @param subjectId   主体 ID
     * @param sbomJson    CycloneDX JSON
     * @return 分类后的构件列表
     */
    public List<ImageComponent> ingest(String subjectType, Long subjectId, String sbomJson) {
        List<ImageComponent> components = parse(sbomJson);
        Optional<ImageProfile> profile = profileRepository.findBySubject(subjectType, subjectId);
        if (profile.isPresent()) {
            Long pid = profile.get().id();
            profileRepository.replaceComponents(pid, components);
            List<ImageFeature> features = tagRules.extract(pid, components);
            profileRepository.mergeFeatures(pid, features);
            if ("base".equals(subjectType)) {
                baseImageRepository.updateComponentCount(subjectId, components.size());
            }
            log.info("[IMAGE SBOM] subject={}/{} components={} features={}", subjectType, subjectId,
                    components.size(), features.size());
        } else {
            log.warn("[IMAGE SBOM] profile missing for {}/{}，仅解析不落库", subjectType, subjectId);
        }
        return components;
    }

    /** 截断超长字符串（DB 列宽保护）。 */
    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    /** 解析 CycloneDX 构件并分类。 */
    public List<ImageComponent> parse(String sbomJson) {
        List<ImageComponent> list = new ArrayList<>();
        if (sbomJson == null || sbomJson.isBlank()) {
            return list;
        }
        try {
            for (JsonNode c : MAPPER.readTree(sbomJson).path("components")) {
                String purl = text(c, "purl");
                String source = source(purl, c);
                String[] eco = ComponentClassifier.classify(purl, source);
                list.add(new ImageComponent(null, null, clip(text(c, "name"), 512), clip(text(c, "version"), 256),
                        clip(text(c, "type"), 128), license(c), purl, clip(source, 64), eco[0], eco[1]));
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE SBOM] parse failed: {}", ex.getMessage());
        }
        return list;
    }

    private String license(JsonNode c) {
        JsonNode licenses = c.path("licenses");
        if (!licenses.isArray() || licenses.isEmpty()) {
            return null;
        }
        JsonNode first = licenses.get(0);
        if (first.has("expression")) {
            return first.path("expression").asText(null);
        }
        JsonNode lic = first.path("license");
        return lic.has("id") ? lic.path("id").asText(null) : lic.path("name").asText(null);
    }

    private String source(String purl, JsonNode component) {
        if (purl != null && purl.startsWith("pkg:")) {
            int slash = purl.indexOf('/');
            return slash > 4 ? purl.substring(4, slash) : "package";
        }
        for (JsonNode p : component.path("properties")) {
            if ("aquasecurity:trivy:Class".equals(p.path("name").asText())) {
                return p.path("value").asText(null);
            }
        }
        return text(component, "type");
    }

    private String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }
}
