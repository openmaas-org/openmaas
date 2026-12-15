/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.port;

import com.maas.dataset.domain.vo.StoredObject;

import java.io.InputStream;

/**
 * 数据集文件存储端口（出站）。
 *
 * <p>分层：domain 定义端口，infrastructure 提供基于 MinIO 的实现。</p>
 */
public interface DatasetFileStorage {

    /**
     * 流式存储文件并返回地址与校验和（一次读取同时计算 sha256）。
     *
     * @param objectKey   对象键（不含桶）
     * @param data        数据流（由实现消费，调用方负责关闭）
     * @param size        字节数，-1 表示未知
     * @param contentType 内容类型，可空
     * @return 存储结果
     */
    StoredObject store(String objectKey, InputStream data, long size, String contentType);

    /**
     * 按 s3://bucket/key 地址打开对象流。
     *
     * @param uri 对象地址
     * @return 对象流（由调用方关闭）
     */
    InputStream openByUri(String uri);
}
