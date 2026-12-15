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
import com.maas.image.app.port.RegistryTransfer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 基础镜像仓内原地迁移：旧仓库 → 新仓库（同 registry，原样复制，保留 digest，不重拉上游）。
 *
 * <p>分层：app。用于命名统一后，把 zot 中已存在的镜像复制到新路径。</p>
 */
@Service
public class BaseImageRelocateService {

    private static final Logger log = LoggerFactory.getLogger(BaseImageRelocateService.class);

    private final RegistryTransfer transfer;
    private final ObjectMapper objectMapper;
    private final RegistryTransfer.Endpoint local;

    public BaseImageRelocateService(RegistryTransfer transfer, ObjectMapper objectMapper,
                                    @Value("${maas.image.registry-url:}") String localUrl,
                                    @Value("${maas.image.registry-user:}") String user,
                                    @Value("${maas.image.registry-password:}") String password) {
        this.transfer = transfer;
        this.objectMapper = objectMapper;
        this.local = new RegistryTransfer.Endpoint(strip(localUrl), user, password);
    }

    private static String strip(String url) {
        return url == null ? "" : url.replaceAll("/+$", "");
    }

    /** 旧仓库：maas/base/<basename(sourceRef)>。 */
    public static String legacyRepository(String sourceRef) {
        String ref = sourceRef == null ? "" : sourceRef.replaceFirst("^https?://", "");
        int at = ref.indexOf('@');
        if (at >= 0) {
            ref = ref.substring(0, at);
        }
        int slash = ref.lastIndexOf('/');
        String name = slash >= 0 ? ref.substring(slash + 1) : ref;
        int colon = name.indexOf(':');
        if (colon >= 0) {
            name = name.substring(0, colon);
        }
        return "maas/base/" + name;
    }

    /**
     * 原地复制到目标仓库，返回 digest。
     *
     * @param legacyRepo 旧仓库
     * @param reference  旧 tag 或 digest
     * @param targetRepo 新仓库
     * @param targetTag  新 tag
     * @return digest
     */
    public String relocate(String legacyRepo, String reference, String targetRepo, String targetTag) {
        return relocate(legacyRepo, reference, targetRepo, targetTag, null, false);
    }

    /**
     * 原地复制到目标仓库（可选清理旧 tag）。
     *
     * @param legacyRepo 旧仓库
     * @param reference  旧 tag 或 digest
     * @param targetRepo 新仓库
     * @param targetTag  新 tag
     * @param legacyTag  旧 tag（pruneOld 时删除）
     * @param pruneOld   是否删除旧 tag
     * @return digest
     */
    public String relocate(String legacyRepo, String reference, String targetRepo, String targetTag,
                           String legacyTag, boolean pruneOld) {
        String digest = reference != null && reference.startsWith("sha256:")
                ? reference
                : transfer.resolveDigest(local, legacyRepo, reference == null ? "latest" : reference)
                    .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "旧仓库镜像不存在: " + legacyRepo + ":" + reference));
        RegistryTransfer.Manifest root = transfer.getManifest(local, legacyRepo, digest)
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "读取旧 manifest 失败: " + legacyRepo));
        copyTree(legacyRepo, targetRepo, root);
        String rootType = mediaTypeOf(root);
        transfer.putManifest(local, targetRepo, digest, rootType, root.body());
        transfer.putManifest(local, targetRepo, targetTag, rootType, root.body());
        if (pruneOld && legacyTag != null && !legacyTag.isBlank()) {
            transfer.deleteManifest(local, legacyRepo, legacyTag);
            log.info("[BASE RELOCATE] pruned old tag {}/{}:{}", legacyRepo, legacyTag);
        }
        log.info("[BASE RELOCATE] {} -> {}:{} @{}", legacyRepo, targetRepo, targetTag, digest);
        return digest;
    }

    /** 原样复制 index 子 manifest 与全部 blob（保留 mediaType/digest）。 */
    private void copyTree(String srcRepo, String dstRepo, RegistryTransfer.Manifest manifest) {
        JsonNode json = parse(manifest.body());
        if (json.has("manifests")) {
            for (JsonNode child : json.path("manifests")) {
                String childDigest = child.path("digest").asText(null);
                if (childDigest == null) {
                    continue;
                }
                Optional<RegistryTransfer.Manifest> childM = transfer.getManifest(local, srcRepo, childDigest);
                if (childM.isPresent()) {
                    copyTree(srcRepo, dstRepo, childM.get());
                    transfer.putManifest(local, dstRepo, childDigest, mediaTypeOf(childM.get()), childM.get().body());
                }
            }
            return;
        }
        JsonNode config = json.path("config");
        if (config.hasNonNull("digest")) {
            transfer.copyBlob(local, srcRepo, config.path("digest").asText(), local, dstRepo, null);
        }
        for (JsonNode layer : json.path("layers")) {
            if (layer.hasNonNull("digest")) {
                transfer.copyBlob(local, srcRepo, layer.path("digest").asText(), local, dstRepo, null);
            }
        }
    }

    /** 以 manifest body 的 mediaType 为准（registry 响应 Content-Type 可能异常）。 */
    private String mediaTypeOf(RegistryTransfer.Manifest manifest) {
        JsonNode json = parse(manifest.body());
        String mt = json.path("mediaType").asText(null);
        if (mt != null && mt.startsWith("application/") && !mt.contains(",")) {
            return mt;
        }
        boolean index = json.has("manifests");
        String fallback = index
                ? "application/vnd.oci.image.index.v1+json"
                : "application/vnd.oci.image.manifest.v1+json";
        String header = manifest.mediaType();
        if (header != null && header.startsWith("application/") && !header.contains(",")) {
            return header;
        }
        return fallback;
    }

    private JsonNode parse(byte[] body) {
        try {
            return objectMapper.readTree(body);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "manifest 解析失败: " + ex.getMessage());
        }
    }
}
