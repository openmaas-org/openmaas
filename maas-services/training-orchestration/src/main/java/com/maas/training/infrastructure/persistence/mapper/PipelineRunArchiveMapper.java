/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.training.infrastructure.persistence.po.PipelineRunArchivePO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 流水线运行归档 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelineRunArchiveMapper extends BaseMapper<PipelineRunArchivePO> {

    /** 幂等 upsert。 */
    @Insert("""
            INSERT INTO pipeline_run_archive (tenant_id, run_id, status, payload_json)
            VALUES (#{tenantId}, #{runId}, #{status}, CAST(#{payloadJson} AS jsonb))
            ON CONFLICT (tenant_id, run_id) DO UPDATE
            SET status = EXCLUDED.status, payload_json = EXCLUDED.payload_json, updated_at = now()
            """)
    int upsert(@Param("tenantId") Long tenantId, @Param("runId") String runId,
               @Param("status") String status, @Param("payloadJson") String payloadJson);
}
