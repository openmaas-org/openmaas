/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.port;

import com.maas.training.domain.vo.ArtifactRegistration;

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
     * 制品名是否已存在（同租户）。
     *
     * @param name 制品名
     * @return 存在返回 true
     */
    default boolean existsByName(String name) {
        return false;
    }
}
