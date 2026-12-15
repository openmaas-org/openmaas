/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.converter;

import com.maas.assistant.domain.entity.ModelConfig;
import com.maas.assistant.infrastructure.persistence.po.ModelConfigPO;

/**
 * 模型配置实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ModelConfigConverter {

    private ModelConfigConverter() {
    }

    /**
     * PO → 领域实体。
     *
     * @param po 持久化对象
     * @return 领域实体；po 为空返回 null
     */
    public static ModelConfig toDomain(ModelConfigPO po) {
        if (po == null) {
            return null;
        }
        ModelConfig config = new ModelConfig();
        config.setId(po.getId());
        config.setTenantId(po.getTenantId());
        config.setProvider(po.getProvider());
        config.setBaseUrl(po.getBaseUrl());
        config.setApiKeyCipher(po.getApiKeyCipher());
        config.setModel(po.getModel());
        config.setTemperature(po.getTemperature());
        config.setMaxTokens(po.getMaxTokens());
        config.setIsDefault(po.getIsDefault());
        config.setCreatedAt(po.getCreatedAt());
        config.setUpdatedAt(po.getUpdatedAt());
        config.setVersion(po.getVersion());
        return config;
    }

    /**
     * 领域实体 → PO。
     *
     * @param config 领域实体
     * @return 持久化对象；config 为空返回 null
     */
    public static ModelConfigPO toPo(ModelConfig config) {
        if (config == null) {
            return null;
        }
        ModelConfigPO po = new ModelConfigPO();
        po.setId(config.getId());
        po.setTenantId(config.getTenantId());
        po.setProvider(config.getProvider());
        po.setBaseUrl(config.getBaseUrl());
        po.setApiKeyCipher(config.getApiKeyCipher());
        po.setModel(config.getModel());
        po.setTemperature(config.getTemperature());
        po.setMaxTokens(config.getMaxTokens());
        po.setIsDefault(config.getIsDefault());
        po.setCreatedAt(config.getCreatedAt());
        po.setUpdatedAt(config.getUpdatedAt());
        po.setVersion(config.getVersion());
        return po;
    }
}
