/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 图像生成任务 Mapper。
 *
 * <p>分层：infrastructure。queued 出队使用 PostgreSQL SKIP LOCKED。</p>
 */
@Mapper
public interface ImageGenTaskMapper extends BaseMapper<ImageGenTaskPO> {

    /**
     * 原子领取一条 queued 任务（必须在事务内调用）。
     *
     * @return 任务；无任务时 null
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM imagegen_task
            WHERE status = 'queued' AND tenant_id = #{tenantId}
            ORDER BY priority DESC, recovery_priority DESC, created_at ASC
            FOR UPDATE SKIP LOCKED
            LIMIT 1
            """)
    ImageGenTaskPO selectNextQueuedForUpdate(@Param("tenantId") Long tenantId);

    /** 查询 queued 任务（调度器跨租户挑选，不做行锁）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM imagegen_task
            WHERE status = 'queued'
            ORDER BY priority DESC, recovery_priority DESC, created_at ASC
            LIMIT #{limit}
            """)
    List<ImageGenTaskPO> selectQueued(@Param("limit") int limit);

    /** 查询某 worker 名下的所有非终态任务（worker 重启对账）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM imagegen_task
            WHERE worker_id = #{workerId}
              AND status IN ('queued', 'leased', 'loading', 'running', 'postprocessing')
            ORDER BY created_at ASC
            """)
    List<ImageGenTaskPO> selectActiveByWorker(@Param("workerId") String workerId);

    /** 按 ID 查询（调度器无租户上下文）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM imagegen_task WHERE id = #{id}")
    ImageGenTaskPO selectByIdAny(@Param("id") Long id);

    /** 条件领取指定 queued 任务。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'leased', worker_id = #{workerId}, lease_until = #{leaseUntil},
                worker_boot_id = #{workerBootId}, lease_token = #{leaseToken},
                recovery_priority = 0,
                attempts = attempts + 1, started_at = COALESCE(started_at, now()),
                updated_at = now()
            WHERE id = #{id} AND status = 'queued'
            """)
    int leaseById(@Param("id") Long id, @Param("workerId") String workerId,
                  @Param("leaseUntil") OffsetDateTime leaseUntil,
                  @Param("workerBootId") String workerBootId,
                  @Param("leaseToken") String leaseToken);

    /** 领取后下发失败：退回 queued（本次尝试已计数）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'queued', worker_id = NULL, lease_until = NULL,
                worker_boot_id = NULL, lease_token = NULL, updated_at = now()
            WHERE id = #{id} AND worker_id = #{workerId} AND status = 'leased'
            """)
    int requeueLease(@Param("id") Long id, @Param("workerId") String workerId);

    /** worker 重启：保留任务 ID/创建时间，清空租约并提升恢复优先级。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'queued', worker_id = NULL, lease_until = NULL,
                worker_boot_id = NULL, lease_token = NULL,
                recovery_count = recovery_count + 1,
                recovery_priority = #{recoveryPriority},
                error_code = NULL, error_message = NULL,
                progress = 0, phase = NULL, current_step = NULL,
                total_steps = NULL, eta_seconds = NULL, updated_at = now()
            WHERE id = #{id} AND worker_id = #{workerId}
              AND status IN ('leased', 'loading', 'running', 'postprocessing')
            """)
    int requeueAfterWorkerRestart(@Param("id") Long id, @Param("workerId") String workerId,
                                  @Param("recoveryPriority") int recoveryPriority);

    /** queued 任务参数缺失等直接失败，避免长期占用队列。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'failed', error_code = #{code}, error_message = #{message},
                finished_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'queued'
            """)
    int failQueued(@Param("id") Long id, @Param("code") String code,
                   @Param("message") String message);

    /**
     * 查询租约已过期的非终态任务。
     *
     * @param now   当前时间
     * @param limit 最大条数
     * @return 任务列表
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM imagegen_task
            WHERE status = 'queued' AND created_at < #{deadline}
            ORDER BY created_at ASC
            LIMIT #{limit}
            """)
    List<ImageGenTaskPO> selectTimedOutQueued(@Param("deadline") OffsetDateTime deadline,
                                           @Param("limit") int limit);

    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM imagegen_task
            WHERE status IN ('leased', 'loading', 'running', 'postprocessing')
              AND lease_until IS NOT NULL
              AND lease_until < #{now}
            ORDER BY lease_until ASC
            LIMIT #{limit}
            """)
    List<ImageGenTaskPO> selectExpiredLeases(@Param("now") OffsetDateTime now,
                                          @Param("limit") int limit);

    /**
     * 查询最早 queued 任务时间。
     *
     * @return 创建时间；无任务时 null
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT MIN(created_at) FROM imagegen_task WHERE status = 'queued' AND tenant_id = #{tenantId}")
    OffsetDateTime selectOldestQueuedAt(@Param("tenantId") Long tenantId);

    /**
     * 条件续租；只有租约仍有效且 worker 匹配时成功。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET lease_until = #{leaseUntil}, updated_at = now()
            WHERE id = #{id} AND worker_id = #{workerId}
              AND status IN ('leased', 'loading', 'running', 'postprocessing')
              AND lease_until IS NOT NULL AND lease_until >= #{now}
            """)
    int renewLease(@Param("id") Long id, @Param("workerId") String workerId,
                   @Param("leaseUntil") OffsetDateTime leaseUntil,
                   @Param("now") OffsetDateTime now);

    /**
     * 条件回收过期租约（未超过尝试次数）。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'queued', lease_until = NULL, worker_id = NULL,
                worker_boot_id = NULL, lease_token = NULL,
                recovery_count = recovery_count + 1, recovery_priority = 100,
                progress = 0, phase = NULL, current_step = NULL,
                total_steps = NULL, eta_seconds = NULL, updated_at = now()
            WHERE id = #{id} AND lease_until IS NOT NULL AND lease_until < #{now}
              AND status IN ('leased', 'loading', 'running', 'postprocessing')
            """)
    int requeueExpired(@Param("id") Long id, @Param("now") OffsetDateTime now);

    /**
     * 条件置失败（超过尝试次数）。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'failed', error_code = #{code}, error_message = #{message},
                lease_until = NULL, worker_id = NULL, worker_boot_id = NULL,
                lease_token = NULL, finished_at = now(), updated_at = now()
            WHERE id = #{id} AND lease_until IS NOT NULL AND lease_until < #{now}
              AND status IN ('leased', 'loading', 'running', 'postprocessing')
            """)
    int failExpired(@Param("id") Long id, @Param("now") OffsetDateTime now,
                    @Param("code") String code, @Param("message") String message);

    /** 队列等待超时置失败（只更新仍为 queued 的任务）。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE imagegen_task
            SET status = 'failed', error_code = 'QUEUE_TIMEOUT',
                error_message = '队列等待超时：无在线 imagegen worker 或 worker 长时间繁忙',
                finished_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'queued'
            """)
    int failQueueTimeout(@Param("id") Long id);
}
