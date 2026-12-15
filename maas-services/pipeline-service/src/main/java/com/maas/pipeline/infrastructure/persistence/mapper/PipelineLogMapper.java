/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineLogPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 流水线日志 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelineLogMapper extends BaseMapper<PipelineLogPO> {

    /** 阶段内下一个日志序号。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT COALESCE(MAX(seq), 0) + 1
            FROM pipeline_run_log
            WHERE run_id = #{runId} AND tenant_id = #{tenantId}
            """)
    long nextSeq(@Param("runId") String runId, @Param("tenantId") Long tenantId);
}
