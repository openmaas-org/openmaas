/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.assistant.infrastructure.persistence.po.ModelConfigPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 模型配置 Mapper。
 *
 * <p>分层：infrastructure。普通查询由租户拦截器注入条件；系统默认查询显式忽略租户。</p>
 */
@Mapper
public interface ModelConfigMapper extends BaseMapper<ModelConfigPO> {

    /**
     * 查询系统级默认配置（tenant_id=0，忽略租户拦截器）。
     *
     * @param provider 提供方标识
     * @return 配置 PO，可空
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT id, tenant_id, provider, base_url, api_key_cipher, model, temperature,"
            + " max_tokens, is_default, created_at, updated_at, version"
            + " FROM model_config WHERE tenant_id = 0 AND provider = #{provider} LIMIT 1")
    ModelConfigPO selectSystemDefault(@Param("provider") String provider);
}
