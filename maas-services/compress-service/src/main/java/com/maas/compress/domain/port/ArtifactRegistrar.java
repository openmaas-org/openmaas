/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.port;

import com.maas.compress.domain.vo.ArtifactRegistration;

/**
 * 制品注册端口（出站）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 调 artifact-service 实现。</p>
 */
public interface ArtifactRegistrar {

    /**
     * 注册制品。
     *
     * @param registration 注册规格
     * @return 新建制品 ID
     */
    Long register(ArtifactRegistration registration);

    /**
     * 晋级制品阶段（REGISTER 步骤）。
     *
     * @param artifactId 制品 ID
     * @param stage      目标阶段 DEV/STAGING/PROD
     * @return 实际阶段
     */
    String promote(Long artifactId, String stage);

    /** 回写评测摘要（发布门禁用）。 */
    void updateEvalSummary(Long artifactId, String evalSummaryJson);

    /** 保存 Model Card。 */
    void updateModelCard(Long artifactId, String modelCardJson);
}
