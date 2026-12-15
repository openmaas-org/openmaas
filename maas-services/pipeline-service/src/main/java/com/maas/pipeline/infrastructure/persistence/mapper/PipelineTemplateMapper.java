/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineTemplatePO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 流水线模板 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelineTemplateMapper extends BaseMapper<PipelineTemplatePO> {

    /** 按 ID 查询，忽略租户过滤（GLOBAL 模板需要跨租户读取）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM pipeline_template WHERE id = #{id} LIMIT 1")
    PipelineTemplatePO selectAnyById(@Param("id") Long id);

    /** 查询当前租户、创建人及全局共享模板。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            <script>
            SELECT * FROM pipeline_template
            WHERE (tenant_id = #{tenantId} OR visibility = 'GLOBAL')
            <if test="kw != null">AND name ILIKE #{kw}</if>
            <if test="userId != null">
              AND (visibility IN ('TENANT', 'GLOBAL') OR created_by = #{userId})
            </if>
            <if test="userId == null">
              AND visibility IN ('TENANT', 'GLOBAL')
            </if>
            ORDER BY updated_at DESC
            LIMIT #{limit}
            </script>
            """)
    List<PipelineTemplatePO> selectVisible(@Param("tenantId") Long tenantId,
                                           @Param("userId") Long userId,
                                           @Param("kw") String keyword,
                                           @Param("limit") int limit);

    /** 平台管理员查询当前租户全部模板（含私有）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            <script>
            SELECT * FROM pipeline_template
            WHERE (tenant_id = #{tenantId} OR visibility = 'GLOBAL')
            <if test="kw != null">AND name ILIKE #{kw}</if>
            ORDER BY updated_at DESC
            LIMIT #{limit}
            </script>
            """)
    List<PipelineTemplatePO> selectVisibleForAdmin(@Param("tenantId") Long tenantId,
                                                   @Param("kw") String keyword,
                                                   @Param("limit") int limit);
}
