/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.domain.repository;

import com.maas.speech.domain.entity.SpeechJob;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 语音任务仓储端口。 */
public interface SpeechJobRepository {

    /** 保存新任务。 */
    SpeechJob save(SpeechJob job);

    /** 按租户查询任务。 */
    Optional<SpeechJob> findById(Long id);

    /** 按产物 ID 查询当前租户任务。 */
    Optional<SpeechJob> findByArtifactId(Long artifactId);

    /** 跨租户系统查询。 */
    Optional<SpeechJob> findByIdSystem(Long id);

    /** 按幂等键查询当前租户/用户任务。 */
    Optional<SpeechJob> findByIdempotency(String userId, String idempotencyKey);

    /** 查询排队任务。 */
    List<SpeechJob> findQueued(int limit);

    /** 查询运行中任务。 */
    List<SpeechJob> findRunning(int limit);

    /** 查询租约过期的运行中任务。 */
    List<SpeechJob> findExpiredRunning(int limit);

    /** 查询已过期终态任务。 */
    List<SpeechJob> findExpiredTerminal(int limit);

    /** 查询当前用户历史（不含 expired/deleted）。 */
    List<SpeechJob> findHistory(String userId, String mode, String status,
                                long page, long size);

    /** 统计当前用户历史条数。 */
    long countHistory(String userId, String mode, String status);

    /** 查询当前用户全部未删除任务（清空历史用）。 */
    List<SpeechJob> findOwned(String userId, int limit);

    /** 逻辑删除任务。 */
    void deleteById(Long id);

    /** 条件领取任务。 */
    boolean lease(Long id, String workerId, Instant leaseUntil);

    /** 记录 worker 任务 ID。 */
    void attachWorkerJob(Long id, String workerJobId, Instant leaseUntil);

    /** worker job 丢失后重新排队。 */
    boolean retryQueued(Long id, String errorCode, String errorMessage);

    /** TTS worker job 丢失后记录新 workerJobId。 */
    void attachWorkerJobRetry(Long id, String workerId, String workerJobId, Instant leaseUntil);

    /** 标记 ASR 成功。 */
    void markSucceeded(Long id, String transcript, String detectedLanguage,
                       Double detectedLanguageProbability, Long inputDurationMs,
                       Instant expiresAt);

    /** 标记 TTS 成功。 */
    void markTtsSucceeded(Long id, Long outputBytes, Long outputDurationMs,
                          String outputSha256, Instant expiresAt);

    /** 标记失败。 */
    void markFailed(Long id, String errorCode, String errorMessage, Instant expiresAt);

    /** 标记取消。 */
    void markCancelled(Long id, Instant expiresAt);

    /** 标记过期并清空内容引用。 */
    void markExpired(Long id);
}
