/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.port;

/**
 * 目录服务端口（跨服务引用解析）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 调用 artifact-service /
 * base-model-service / dataset-service 实现。</p>
 */
public interface CatalogClient {

    /**
     * 目录项。
     *
     * @param kind       类型: base_model / artifact / dataset
     * @param id         对象 ID
     * @param name       名称
     * @param status     状态
     * @param storageUri 存储地址，可空
     * @param baseModelId 基模 ID（仅 artifact 有值），可空
     * @param sizeBytes 体积（字节），可空
     * @param purpose 数据用途（仅 dataset 有值），可空
     * @param scanDisposition 数据扫描处置（仅 dataset 有值），可空
     */
    record CatalogItem(String kind, Long id, String name, String status,
                       String storageUri, Long baseModelId, Long sizeBytes,
                       String purpose, String scanDisposition) {
        /** 兼容旧调用：无体积/治理字段。 */
        public CatalogItem(String kind, Long id, String name, String status,
                           String storageUri, Long baseModelId) {
            this(kind, id, name, status, storageUri, baseModelId, null, null, null);
        }

        /** 兼容旧调用：有体积、无治理字段。 */
        public CatalogItem(String kind, Long id, String name, String status,
                           String storageUri, Long baseModelId, Long sizeBytes) {
            this(kind, id, name, status, storageUri, baseModelId, sizeBytes, null, null);
        }
    }

    /**
     * 查询基模；不存在抛业务异常 40400。
     *
     * @param id 基模 ID
     * @return 目录项
     */
    CatalogItem requireBaseModel(Long id);

    /**
     * 查询制品；不存在抛业务异常 40400。
     *
     * @param id 制品 ID
     * @return 目录项
     */
    CatalogItem requireArtifact(Long id);

    /**
     * 查询数据集；不存在抛业务异常 40400。
     *
     * @param id 数据集 ID
     * @return 目录项
     */
    CatalogItem requireDataset(Long id);
}
