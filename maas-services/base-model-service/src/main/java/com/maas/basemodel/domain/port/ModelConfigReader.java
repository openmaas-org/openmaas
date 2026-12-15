/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.port;

/**
 * 模型配置文件读取端口（config.json）。
 *
 * <p>分层：domain/port，infrastructure 提供 MinIO 实现。</p>
 */
public interface ModelConfigReader {

    /**
     * 读取模型 config.json 文本内容。
     *
     * @param modelUri 模型存储前缀（s3://bucket/prefix/）
     * @return config.json 文本；不存在或读取失败返回 null
     */
    String readConfig(String modelUri);
}
