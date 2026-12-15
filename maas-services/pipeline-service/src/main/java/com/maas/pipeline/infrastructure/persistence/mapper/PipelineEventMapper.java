/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineEventPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 流水线事件 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelineEventMapper extends BaseMapper<PipelineEventPO> {

    /** 运行内下一个事件序号。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT COALESCE(MAX(seq), 0) + 1
            FROM pipeline_stage_event
            WHERE run_id = #{runId} AND tenant_id = #{tenantId}
            """)
    long nextSeq(@Param("runId") String runId, @Param("tenantId") Long tenantId);
}
