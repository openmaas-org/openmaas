/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.speech.infrastructure.persistence.po.SpeechJobPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/** 语音任务 Mapper；调度/轮询使用系统查询，显式忽略租户拦截。 */
@Mapper
public interface SpeechJobMapper extends BaseMapper<SpeechJobPO> {

    /** 领取最早的排队任务。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM speech_job
            WHERE status = 'queued'
            ORDER BY created_at ASC
            LIMIT #{limit}
            """)
    List<SpeechJobPO> selectQueued(@Param("limit") int limit);

    /** 查询运行中的任务。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM speech_job
            WHERE status = 'running'
            ORDER BY updated_at ASC
            LIMIT #{limit}
            """)
    List<SpeechJobPO> selectRunning(@Param("limit") int limit);

    /** 租约过期的运行中任务。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM speech_job
            WHERE status = 'running' AND lease_until IS NOT NULL AND lease_until < now()
            ORDER BY lease_until ASC
            LIMIT #{limit}
            """)
    List<SpeechJobPO> selectExpiredRunning(@Param("limit") int limit);

    /** 已过期终态任务。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM speech_job
            WHERE status IN ('succeeded', 'failed', 'cancelled')
              AND expires_at IS NOT NULL AND expires_at < now()
            ORDER BY expires_at ASC
            LIMIT #{limit}
            """)
    List<SpeechJobPO> selectExpiredTerminal(@Param("limit") int limit);

    /** 按 ID 查询，跨租户调度使用。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM speech_job WHERE id = #{id}")
    SpeechJobPO selectByIdSystem(@Param("id") Long id);

    /** 条件领取任务：仅 queued 可进入 running。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'running',
                worker_id = #{workerId},
                lease_until = #{leaseUntil},
                started_at = COALESCE(started_at, now()),
                updated_at = now(),
                attempts = attempts + 1,
                version = version + 1
            WHERE id = #{id} AND status = 'queued'
            """)
    int lease(@Param("id") Long id, @Param("workerId") String workerId,
              @Param("leaseUntil") OffsetDateTime leaseUntil);

    /** 记录 worker 任务 ID 并续租。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET worker_job_id = #{workerJobId},
                lease_until = #{leaseUntil},
                updated_at = now(),
                version = version + 1
            WHERE id = #{id} AND status = 'running'
            """)
    int attachWorkerJob(@Param("id") Long id, @Param("workerJobId") String workerJobId,
                        @Param("leaseUntil") OffsetDateTime leaseUntil);

    /** worker job 丢失后重新排队；保留输入对象与尝试次数。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
               SET status = 'queued',
                   worker_id = NULL,
                   worker_job_id = NULL,
                   lease_until = NULL,
                   error_code = #{errorCode},
                   error_message = #{errorMessage},
                   finished_at = NULL,
                   updated_at = now(),
                   attempts = attempts + 1,
                   version = version + 1
             WHERE id = #{id} AND status = 'running'
            """)
    int retryQueued(@Param("id") Long id, @Param("errorCode") String errorCode,
                    @Param("errorMessage") String errorMessage);

    /** TTS worker job 丢失后重新提交；更新 workerJobId 与租约。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
               SET status = 'running',
                   worker_id = #{workerId},
                   worker_job_id = #{workerJobId},
                   lease_until = #{leaseUntil},
                   error_code = NULL,
                   error_message = NULL,
                   updated_at = now(),
                   attempts = attempts + 1,
                   version = version + 1
             WHERE id = #{id} AND status = 'running'
            """)
    int attachWorkerJobRetry(@Param("id") Long id, @Param("workerId") String workerId,
                             @Param("workerJobId") String workerJobId,
                             @Param("leaseUntil") OffsetDateTime leaseUntil);

    /** 成功：写入转写并清空输入引用。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'succeeded',
                transcript = #{transcript},
                detected_language = #{detectedLanguage},
                detected_language_probability = #{detectedLanguageProbability},
                input_duration_ms = #{inputDurationMs},
                input_bucket = NULL,
                input_object_key = NULL,
                finished_at = now(),
                updated_at = now(),
                expires_at = #{expiresAt},
                version = version + 1
            WHERE id = #{id} AND status = 'running'
            """)
    int markSucceeded(@Param("id") Long id, @Param("transcript") String transcript,
                      @Param("detectedLanguage") String detectedLanguage,
                      @Param("detectedLanguageProbability") Double detectedLanguageProbability,
                      @Param("inputDurationMs") Long inputDurationMs,
                      @Param("expiresAt") OffsetDateTime expiresAt);

    /** TTS 成功：写入产物元数据。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'succeeded',
                output_bytes = #{outputBytes},
                output_duration_ms = #{outputDurationMs},
                output_sha256 = #{outputSha256},
                finished_at = now(),
                updated_at = now(),
                expires_at = #{expiresAt},
                version = version + 1
            WHERE id = #{id} AND status = 'running'
            """)
    int markTtsSucceeded(@Param("id") Long id, @Param("outputBytes") Long outputBytes,
                         @Param("outputDurationMs") Long outputDurationMs,
                         @Param("outputSha256") String outputSha256,
                         @Param("expiresAt") OffsetDateTime expiresAt);

    /** 失败：写入安全错误摘要并清空输入引用。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'failed',
                error_code = #{errorCode},
                error_message = #{errorMessage},
                input_bucket = NULL,
                input_object_key = NULL,
                finished_at = now(),
                updated_at = now(),
                expires_at = #{expiresAt},
                version = version + 1
            WHERE id = #{id} AND status IN ('queued', 'running')
            """)
    int markFailed(@Param("id") Long id, @Param("errorCode") String errorCode,
                   @Param("errorMessage") String errorMessage,
                   @Param("expiresAt") OffsetDateTime expiresAt);

    /** 过期：清空可保留内容，保留任务元数据。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'expired',
                transcript = NULL,
                tts_text_cipher = NULL,
                input_bucket = NULL,
                input_object_key = NULL,
                output_bucket = NULL,
                output_object_key = NULL,
                output_bytes = NULL,
                output_sha256 = NULL,
                finished_at = COALESCE(finished_at, now()),
                updated_at = now(),
                version = version + 1
            WHERE id = #{id} AND status IN ('succeeded', 'failed', 'cancelled')
            """)
    int markExpired(@Param("id") Long id);

    /** 取消：清空输入引用。 */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE speech_job
            SET status = 'cancelled',
                input_bucket = NULL,
                input_object_key = NULL,
                finished_at = now(),
                updated_at = now(),
                expires_at = #{expiresAt},
                version = version + 1
            WHERE id = #{id} AND status IN ('queued', 'running')
            """)
    int markCancelled(@Param("id") Long id, @Param("expiresAt") OffsetDateTime expiresAt);
}
