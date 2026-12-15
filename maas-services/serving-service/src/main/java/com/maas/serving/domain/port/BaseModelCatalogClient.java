/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

/**
 * 基模目录端口（读 base-model-service）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 实现。用于 LoRA 适配器推理时解析基座存储地址。</p>
 */
public interface BaseModelCatalogClient {

    /**
     * 基模信息。
     *
     * @param id         基模 ID
     * @param status     状态
     * @param storageUri 模型存储前缀
     */
    record BaseModelInfo(Long id, String status, String storageUri, String checksum) {
        /** 兼容旧调用方。 */
        public BaseModelInfo(Long id, String status, String storageUri) {
            this(id, status, storageUri, null);
        }
    }

    /**
     * 查询基模；不存在抛业务异常。
     *
     * @param id 基模 ID
     * @return 基模信息
     */
    BaseModelInfo requireBaseModel(Long id);

    /**
     * 基模变体信息。
     *
     * @param id          变体 ID
     * @param baseModelId 基模 ID
     * @param status      变体状态
     * @param downloadUri 入口下载地址
     * @param entryDigest 入口 digest
     * @param schedulable 是否可调度
     */
    record VariantInfo(Long id, Long baseModelId, String status, String downloadUri,
                       String entryDigest, boolean schedulable, String parentModelName) {
        /** 兼容旧调用方。 */
        public VariantInfo(Long id, Long baseModelId, String status, String downloadUri,
                           String entryDigest, boolean schedulable) {
            this(id, baseModelId, status, downloadUri, entryDigest, schedulable, null);
        }
    }

    /**
     * 查询变体；不存在或不可调度时抛业务异常。
     *
     * @param variantId 变体 ID
     * @return 变体信息
     */
    VariantInfo requireVariant(Long variantId);

    /** 按仓库名查找父模型（用于 Viggle 等 adapter 组合）；未实现时返回 empty。 */
    default java.util.Optional<BaseModelInfo> findBaseModelByName(String name) {
        return java.util.Optional.empty();
    }
}
