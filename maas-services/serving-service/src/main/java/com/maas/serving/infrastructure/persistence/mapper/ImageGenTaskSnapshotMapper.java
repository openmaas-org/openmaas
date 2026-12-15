/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskSnapshotPO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 图像生成过程快照 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface ImageGenTaskSnapshotMapper extends BaseMapper<ImageGenTaskSnapshotPO> {

    /** 插入快照；同一任务同一步重复上报时忽略，避免 PostgreSQL 事务被约束错误中断。 */
    @Insert("""
            INSERT INTO imagegen_task_snapshot
                (id, tenant_id, task_id, step, total_steps, bucket, object_key,
                 checksum, size_bytes, trigger_type, created_at)
            VALUES
                (#{id}, #{tenantId}, #{taskId}, #{step}, #{totalSteps}, #{bucket}, #{objectKey},
                 #{checksum}, #{sizeBytes}, #{triggerType}, #{createdAt})
            ON CONFLICT (task_id, step) DO NOTHING
            """)
    int insertIgnore(@Param("id") Long id, @Param("tenantId") Long tenantId,
                     @Param("taskId") Long taskId, @Param("step") Integer step,
                     @Param("totalSteps") Integer totalSteps, @Param("bucket") String bucket,
                     @Param("objectKey") String objectKey, @Param("checksum") String checksum,
                     @Param("sizeBytes") Long sizeBytes, @Param("triggerType") String triggerType,
                     @Param("createdAt") java.time.OffsetDateTime createdAt);
}
