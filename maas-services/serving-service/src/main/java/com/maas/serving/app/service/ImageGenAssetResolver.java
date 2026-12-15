/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.serving.domain.port.ArtifactCatalogClient;
import com.maas.serving.domain.port.BaseModelCatalogClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 图像生成平台资产解析：ID → 受控 URI/digest。
 *
 * <p>分层：app。只解析平台可调度资产，拒绝客户端伪造地址。</p>
 */
@Service
public class ImageGenAssetResolver {

    private static final Logger log = LoggerFactory.getLogger(ImageGenAssetResolver.class);

    private final BaseModelCatalogClient baseModelClient;
    private final ArtifactCatalogClient artifactClient;

    public ImageGenAssetResolver(BaseModelCatalogClient baseModelClient,
                                 ArtifactCatalogClient artifactClient) {
        this.baseModelClient = baseModelClient;
        this.artifactClient = artifactClient;
    }

    /**
     * 解析基模变体。
     *
     * @param baseModelId 基模 ID
     * @param variantId   变体 ID
     * @return 受控地址与 digest
     */
    public ResolvedAsset resolveBase(Long baseModelId, Long variantId) {
        BaseModelCatalogClient.VariantInfo variant = baseModelClient.requireVariant(variantId);
        if (baseModelId != null && !baseModelId.equals(variant.baseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "变体不属于所选基模: " + variantId);
        }
        if (variant.parentModelName() != null && !variant.parentModelName().isBlank()) {
            BaseModelCatalogClient.BaseModelInfo parent = baseModelClient
                    .findBaseModelByName(variant.parentModelName())
                    .orElseThrow(() -> new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                            "量化变体的父模型不可用: " + variant.parentModelName()));
            if (parent.storageUri() == null || parent.storageUri().isBlank()) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "父模型缺少模型地址: " + variant.parentModelName());
            }
            if (variant.downloadUri() == null || variant.downloadUri().isBlank()) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "量化 transformer 缺少文件地址: " + variantId);
            }
            String parentDigest = shaDigest(parent.checksum() == null || parent.checksum().isBlank()
                    ? "model-" + parent.id() : parent.checksum());
            return new ResolvedAsset(parent.storageUri(), parentDigest,
                    variant.downloadUri(), shaDigest(variant.entryDigest()), true);
        }
        // 完整模型变体（finetune/base）优先使用基模真实 checksum，避免 synthetic digest
        // 导致已有缓存无法命中。
        BaseModelCatalogClient.BaseModelInfo base = null;
        try {
            base = baseModelClient.requireBaseModel(variant.baseModelId());
        } catch (Exception ex) {  // noqa: BLE001 - 兼容旧测试/目录暂不可用
            log.warn("[IMAGE GEN ASSET] base model lookup failed id={}: {}",
                    variant.baseModelId(), ex.getMessage());
        }
        String uri = base == null || base.storageUri() == null || base.storageUri().isBlank()
                ? variant.downloadUri() : base.storageUri();
        String digest = base == null || base.checksum() == null || base.checksum().isBlank()
                ? shaDigest(variant.entryDigest()) : shaDigest(base.checksum());
        if (uri == null || uri.isBlank() || digest == null || digest.isBlank()) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                    "基模变体缺少模型地址或 digest: " + variantId);
        }
        return new ResolvedAsset(uri, digest);
    }

    /**
     * 解析 LoRA 制品。
     *
     * @param artifactId 制品 ID
     * @param baseModelId 基模 ID，可空
     * @return 受控地址与 digest
     */
    public ResolvedAsset resolveAdapter(Long artifactId, Long baseModelId) {
        ArtifactCatalogClient.ArtifactInfo artifact = artifactClient.requireArtifact(artifactId);
        if (!"available".equalsIgnoreCase(artifact.status())) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "LoRA 制品不可用");
        }
        if (artifact.artifactType() != null
                && !"adapter".equalsIgnoreCase(artifact.artifactType())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "制品不是适配器类型");
        }
        if (artifact.storageUri() == null || artifact.storageUri().isBlank()) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "LoRA 制品缺少存储地址");
        }
        if (artifact.checksum() == null || artifact.checksum().isBlank()) {
            throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE, "LoRA 制品缺少 checksum");
        }
        if (baseModelId != null && artifact.baseModelId() != null
                && !baseModelId.equals(artifact.baseModelId())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "LoRA 制品不属于所选基模");
        }
        String digest = artifact.checksum().startsWith("sha256:")
                ? artifact.checksum() : "sha256:" + artifact.checksum();
        return new ResolvedAsset(artifact.storageUri(), digest);
    }

    /** 统一 digest 前缀，避免同一 checksum 因 sha256: 前缀不同导致缓存 key 分裂。 */
    private static String shaDigest(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.startsWith("sha256:") ? value : "sha256:" + value;
    }

    /**
     * 解析后的资产地址。
     *
     * @param uri    受控 s3:// 地址
     * @param digest 不可变 digest，可空（制品由服务端补充）
     */
    public record ResolvedAsset(String uri, String digest,
                                String quantizedTransformerUri,
                                String quantizedTransformerDigest,
                                boolean quantized) {
        /** 兼容普通基模变体。 */
        public ResolvedAsset(String uri, String digest) {
            this(uri, digest, null, null, false);
        }
    }
}
