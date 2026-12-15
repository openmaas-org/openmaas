/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.repository;

import com.maas.assistant.domain.entity.ModelConfig;

import java.util.Optional;

/**
 * 模型配置仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface ModelConfigRepository {

    /**
     * 查询当前租户的配置。
     *
     * @param provider 提供方标识
     * @return 配置，可空
     */
    Optional<ModelConfig> findByProvider(String provider);

    /**
     * 查询系统级默认配置（tenant_id=0，忽略租户拦截器）。
     *
     * @param provider 提供方标识
     * @return 配置，可空
     */
    Optional<ModelConfig> findSystemDefault(String provider);

    /**
     * 新增并回填 ID。
     *
     * @param config 配置
     * @return 持久化后的配置
     */
    ModelConfig save(ModelConfig config);

    /**
     * 更新。
     *
     * @param config 配置
     */
    void update(ModelConfig config);
}
