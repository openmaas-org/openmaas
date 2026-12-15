/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

/**
 * 制品目录端口（读 artifact-service）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 实现。</p>
 */
public interface ArtifactCatalogClient {

    /**
     * 制品信息。
     *
     * @param id         制品 ID
     * @param name       名称
     * @param status     状态
     * @param artifactType 制品类型
     * @param storageUri 存储地址
     * @param format     格式
     * @param baseModelId 基模 ID，可空
     * @param mode       训练模式（lora/qlora/full 等），可空
     * @param checksum   制品 sha256，可空
     */
    record ArtifactInfo(Long id, String name, String status, String artifactType,
                        String storageUri, String format, Long baseModelId, String mode,
                        String checksum) {

        /** 兼容旧调用：无 checksum。 */
        public ArtifactInfo(Long id, String name, String status, String artifactType,
                            String storageUri, String format, Long baseModelId, String mode) {
            this(id, name, status, artifactType, storageUri, format, baseModelId, mode, null);
        }
    }

    /**
     * 查询制品；不存在抛 40400。
     *
     * @param id 制品 ID
     * @return 制品信息
     */
    ArtifactInfo requireArtifact(Long id);
}
