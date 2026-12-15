/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.port;

/**
 * 评测摘要回写端口（出站，写 artifact-service）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 实现。</p>
 */
public interface ArtifactSummaryWriter {

    /**
     * 回写制品评测摘要。
     *
     * @param artifactId  制品 ID
     * @param summaryJson 摘要 JSON
     */
    void write(Long artifactId, String summaryJson);
}
