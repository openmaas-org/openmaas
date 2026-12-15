/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.app.port.RegistryClient;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.app.support.ComponentTagRules;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 镜像结构检视：解析 manifest/config/分层，落库 image_profile/image_layer。
 *
 * <p>结构层不依赖 Docker/解包，仅通过 OCI Registry v2 读取，稳定且可离线。</p>
 */
@Service
public class ImageInspectionService {

    private static final Logger log = LoggerFactory.getLogger(ImageInspectionService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final RegistryClient registryClient;
    private final ImageProfileRepository profileRepository;
    private final ComponentTagRules tagRules;
    private final BaseImageRepository baseImageRepository;

    public ImageInspectionService(RegistryClient registryClient, ImageProfileRepository profileRepository,
                                  ComponentTagRules tagRules, BaseImageRepository baseImageRepository) {
        this.registryClient = registryClient;
        this.profileRepository = profileRepository;
        this.tagRules = tagRules;
        this.baseImageRepository = baseImageRepository;
    }

    /**
     * 检视镜像结构并持久化。
     *
     * @param subjectType base/artifact
     * @param subjectId   主体 ID
     * @param tenantId    租户（基础镜像为 0）
     * @param repository  仓库
     * @param reference   tag 或 digest
     * @param sourceRef   源端全路径（可空）
     * @param localRef    本地仓库全路径（可空）
     * @return 结构档案
     */
    public ImageProfile inspect(String subjectType, Long subjectId, Long tenantId, String repository,
                                String reference, String sourceRef, String localRef) {
        String digest = registryClient.resolveDigest(repository, reference)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "镜像不存在或无法解析: " + repository + "@" + reference));
        Optional<RegistryClient.Manifest> manifestOpt = registryClient.getManifest(repository, digest);
        if (manifestOpt.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "镜像 manifest 不存在: " + repository + "@" + digest);
        }
        RegistryClient.Manifest manifest = manifestOpt.get();
        JsonNode manifestJson = parse(manifest.body());

        // 多平台索引：digest 保持 index 摘要，子平台摘要单独收集
        java.util.List<String> platformDigests = new java.util.ArrayList<>();
        if (manifestJson.has("manifests")) {
            for (JsonNode child : manifestJson.path("manifests")) {
                String cd = child.path("digest").asText(null);
                if (cd != null && !cd.isBlank()) {
                    platformDigests.add(cd);
                }
            }
            JsonNode child = manifestJson.path("manifests").path(0);
            String childDigest = child.path("digest").asText(null);
            if (childDigest != null) {
                manifest = registryClient.getManifest(repository, childDigest)
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "平台 manifest 不存在: " + childDigest));
                manifestJson = parse(manifest.body());
            }
        }
        String platformDigestsJson = platformDigests.isEmpty() ? null : writeJson(platformDigests);

        String configMediaType = manifestJson.path("config").path("mediaType").asText("");
        boolean artifact = !configMediaType.isBlank() && !configMediaType.contains("image.config");
        String configDigest = manifestJson.path("config").path("digest").asText(null);
        JsonNode config = configDigest == null ? MAPPER.createObjectNode()
                : registryClient.getBlob(repository, configDigest).map(this::parse).orElse(MAPPER.createObjectNode());

        List<ImageLayer> layers = buildLayers(manifestJson.path("layers"), config.path("history"));
        long totalSize = layers.stream().filter(l -> l.sizeBytes() != null).mapToLong(ImageLayer::sizeBytes).sum();
        String os = text(config, "os");
        String architecture = text(config, "architecture");
        String variant = text(config, "variant");
        OffsetDateTime publishedAt = parseTime(text(config, "created"));

        ImageProfile profile = new ImageProfile(null, tenantId == null ? 0L : tenantId, subjectType, subjectId,
                repository, digest, manifest.mediaType(), os, architecture, variant, totalSize,
                (int) layers.stream().filter(l -> !l.emptyLayer()).count(),
                config.isMissingNode() ? null : config.toString(), sourceRef, localRef,
                "structural", "oci-registry", null, publishedAt, OffsetDateTime.now(), platformDigestsJson);

        Optional<ImageProfile> existing = profileRepository.findBySubject(subjectType, subjectId);
        if (existing.isPresent()) {
            ImageProfile merged = new ImageProfile(existing.get().id(), profile.tenantId(), profile.subjectType(),
                    profile.subjectId(), profile.repository(), profile.digest(), profile.mediaType(), profile.os(),
                    profile.architecture(), profile.variant(), profile.sizeBytes(), profile.layerCount(),
                    profile.configJson(), profile.sourceRef() != null ? profile.sourceRef() : existing.get().sourceRef(),
                    profile.localRef() != null ? profile.localRef() : existing.get().localRef(),
                    existing.get().scanStatus() != null && !"structural".equals(existing.get().scanStatus())
                            ? existing.get().scanStatus() : profile.scanStatus(),
                    existing.get().scanner(), existing.get().scannerVersion(),
                    publishedAt != null ? publishedAt : existing.get().publishedAt(), existing.get().scannedAt(),
                    platformDigestsJson);
            profileRepository.update(merged);
            profileRepository.replaceLayers(merged.id(), layers);
            mergeStructureFeatures(merged.id(), config, layers);
            updateBaseStats(subjectType, subjectId, merged, artifact);
            log.info("[IMAGE INSPECT] updated {} {} layers={}", repository, digest, layers.size());
            return merged;
        }
        ImageProfile saved = profileRepository.save(profile);
        profileRepository.replaceLayers(saved.id(), layers);
        if (!artifact) {
            mergeStructureFeatures(saved.id(), config, layers);
        }
        updateBaseStats(subjectType, subjectId, saved, artifact);
        log.info("[IMAGE INSPECT] created {} {} layers={}", repository, digest, layers.size());
        return saved;
    }

    /** 序列化为 JSON（失败返回 null）。 */
    private static String writeJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 回填 base_image 结构冗余列（分层数/分析时间）。 */
    private void updateBaseStats(String subjectType, Long subjectId, ImageProfile profile, boolean artifact) {
        if ("base".equals(subjectType)) {
            baseImageRepository.updateAnalysis(subjectId, profile.layerCount(), profile.scannedAt());
            baseImageRepository.updateArtifact(subjectId, artifact);
        }
    }

    /** 从结构（config/历史）抽取特征并合并落库。 */
    private void mergeStructureFeatures(Long profileId, JsonNode config, List<ImageLayer> layers) {
        try {
            var features = tagRules.extractFromStructure(profileId, config, layers);
            profileRepository.mergeFeatures(profileId, features);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE INSPECT] feature extraction failed: {}", ex.getMessage());
        }
    }

    /** 按 history 与 manifest layers 对齐构建分层列表（保留空层）。 */
    private List<ImageLayer> buildLayers(JsonNode manifestLayers, JsonNode history) {
        List<ImageLayer> layers = new ArrayList<>();
        int ptr = 0;
        int seq = 0;
        if (history != null && history.isArray() && !history.isEmpty()) {
            for (JsonNode h : history) {
                boolean empty = h.path("empty_layer").asBoolean(false);
                String createdBy = h.path("created_by").asText(null);
                if (empty) {
                    layers.add(new ImageLayer(null, null, seq++, null, null, null, createdBy, true));
                    continue;
                }
                JsonNode l = ptr < manifestLayers.size() ? manifestLayers.get(ptr++) : null;
                layers.add(new ImageLayer(null, null, seq++, l == null ? null : l.path("digest").asText(null),
                        l == null ? null : l.path("size").asLong(), l == null ? null : l.path("mediaType").asText(null),
                        createdBy, false));
            }
        }
        // 无 history：退化为 manifest layers
        while (ptr < manifestLayers.size()) {
            JsonNode l = manifestLayers.get(ptr++);
            layers.add(new ImageLayer(null, null, seq++, l.path("digest").asText(null), l.path("size").asLong(),
                    l.path("mediaType").asText(null), null, false));
        }
        return layers;
    }

    private JsonNode parse(byte[] body) {
        try {
            return MAPPER.readTree(body);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "镜像 JSON 解析失败: " + ex.getMessage());
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? null : v.asText();
    }

    /** 解析 RFC3339 时间（config.created）。 */
    private OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }
}
