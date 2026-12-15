/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.port;

/**
 * 数据集目录端口。
 *
 * <p>分层：domain 定义端口；infrastructure 通过 dataset-service 解析平台数据集。</p>
 */
public interface DatasetCatalogClient {

    /**
     * 数据集目录项。
     *
     * @param id         数据集 ID
     * @param name       数据集名
     * @param status     状态
     * @param storageUri 存储地址
     * @param checksum        校验和
     * @param purpose         数据用途
     * @param scanDisposition 扫描处置
     */
    record DatasetItem(Long id, String name, String status,
                       String storageUri, String checksum, String purpose,
                       String scanDisposition) {
    }

    /**
     * 查询数据集；不存在或不可用时抛业务异常。
     *
     * @param id 数据集 ID
     * @return 目录项
     */
    DatasetItem require(Long id);
}
