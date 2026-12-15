/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelineRunPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 流水线运行 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelineRunMapper extends BaseMapper<PipelineRunPO> {

    /** 领取一个可执行运行（手动租户条件，避免拦截器重写锁子句）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM pipeline_run
            WHERE status = 'QUEUED' AND available_at <= now()
              AND tenant_id = #{tenantId}
            ORDER BY priority DESC, created_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    PipelineRunPO claimNext(@Param("tenantId") Long tenantId);

    /** 领取租约过期的运行。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM pipeline_run
            WHERE status = 'RUNNING'
              AND lease_until < now()
              AND lease_attempt < max_lease_attempts
              AND tenant_id = #{tenantId}
            ORDER BY created_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    PipelineRunPO claimExpired(@Param("tenantId") Long tenantId);

    /** 租约耗尽的运行置为失败。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE pipeline_run
            SET status = 'FAILED',
                error_code = 'LEASE_EXHAUSTED',
                error_message = 'executor lease attempts exhausted',
                finished_at = now(),
                updated_at = now(),
                lease_owner = NULL,
                lease_until = NULL
            WHERE status = 'RUNNING'
              AND lease_until < now()
              AND lease_attempt >= max_lease_attempts
              AND tenant_id = #{tenantId}
            """)
    int failExpiredLeases(@Param("tenantId") Long tenantId);
}
