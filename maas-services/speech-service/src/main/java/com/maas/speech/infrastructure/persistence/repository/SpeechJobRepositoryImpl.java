/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.repository.SpeechJobRepository;
import com.maas.speech.infrastructure.persistence.converter.SpeechJobConverter;
import com.maas.speech.infrastructure.persistence.mapper.SpeechJobMapper;
import com.maas.speech.infrastructure.persistence.po.SpeechJobPO;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** 语音任务仓储实现。 */
@Repository
public class SpeechJobRepositoryImpl implements SpeechJobRepository {

    private final SpeechJobMapper mapper;

    public SpeechJobRepositoryImpl(SpeechJobMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public SpeechJob save(SpeechJob job) {
        mapper.insert(SpeechJobConverter.toPo(job));
        return job;
    }

    @Override
    public Optional<SpeechJob> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(SpeechJobConverter::toDomain);
    }

    @Override
    public Optional<SpeechJob> findByArtifactId(Long artifactId) {
        SpeechJobPO po = mapper.selectOne(new LambdaQueryWrapper<SpeechJobPO>()
                .eq(SpeechJobPO::getArtifactId, artifactId)
                .last("LIMIT 1"));
        return Optional.ofNullable(po).map(SpeechJobConverter::toDomain);
    }

    @Override
    public Optional<SpeechJob> findByIdSystem(Long id) {
        return Optional.ofNullable(mapper.selectByIdSystem(id)).map(SpeechJobConverter::toDomain);
    }

    @Override
    public Optional<SpeechJob> findByIdempotency(String userId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        SpeechJobPO po = mapper.selectOne(new LambdaQueryWrapper<SpeechJobPO>()
                .eq(SpeechJobPO::getUserId, userId)
                .eq(SpeechJobPO::getIdempotencyKey, idempotencyKey)
                .last("LIMIT 1"));
        return Optional.ofNullable(po).map(SpeechJobConverter::toDomain);
    }

    @Override
    public List<SpeechJob> findQueued(int limit) {
        return mapper.selectQueued(limit).stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public List<SpeechJob> findRunning(int limit) {
        return mapper.selectRunning(limit).stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public List<SpeechJob> findExpiredRunning(int limit) {
        return mapper.selectExpiredRunning(limit).stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public List<SpeechJob> findExpiredTerminal(int limit) {
        return mapper.selectExpiredTerminal(limit).stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public List<SpeechJob> findHistory(String userId, String mode, String status,
                                       long page, long size) {
        Page<SpeechJobPO> result = mapper.selectPage(new Page<>(page, size),
                historyQuery(userId, mode, status).orderByDesc(SpeechJobPO::getCreatedAt));
        return result.getRecords().stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public long countHistory(String userId, String mode, String status) {
        Long count = mapper.selectCount(historyQuery(userId, mode, status));
        return count == null ? 0 : count;
    }

    @Override
    public List<SpeechJob> findOwned(String userId, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<SpeechJobPO>()
                        .eq(SpeechJobPO::getUserId, userId)
                        .eq(SpeechJobPO::getSource, "center")
                        .orderByAsc(SpeechJobPO::getCreatedAt)
                        .last("LIMIT " + limit))
                .stream().map(SpeechJobConverter::toDomain).toList();
    }

    @Override
    public void deleteById(Long id) {
        mapper.deleteById(id);
    }

    private LambdaQueryWrapper<SpeechJobPO> historyQuery(String userId, String mode,
                                                         String status) {
        LambdaQueryWrapper<SpeechJobPO> query = new LambdaQueryWrapper<SpeechJobPO>()
                .eq(SpeechJobPO::getUserId, userId)
                .eq(SpeechJobPO::getSource, "center")
                .ne(SpeechJobPO::getStatus, "expired");
        if (mode != null && !mode.isBlank()) {
            query.eq(SpeechJobPO::getMode, mode);
        }
        if (status != null && !status.isBlank()) {
            query.eq(SpeechJobPO::getStatus, status);
        }
        return query;
    }

    @Override
    public boolean lease(Long id, String workerId, Instant leaseUntil) {
        return mapper.lease(id, workerId, offset(leaseUntil)) > 0;
    }

    @Override
    public void attachWorkerJob(Long id, String workerJobId, Instant leaseUntil) {
        mapper.attachWorkerJob(id, workerJobId, offset(leaseUntil));
    }

    @Override
    public boolean retryQueued(Long id, String errorCode, String errorMessage) {
        return mapper.retryQueued(id, errorCode, errorMessage) > 0;
    }

    @Override
    public void attachWorkerJobRetry(Long id, String workerId, String workerJobId,
                                     Instant leaseUntil) {
        mapper.attachWorkerJobRetry(id, workerId, workerJobId, offset(leaseUntil));
    }

    @Override
    public void markSucceeded(Long id, String transcript, String detectedLanguage,
                              Double detectedLanguageProbability, Long inputDurationMs,
                              Instant expiresAt) {
        mapper.markSucceeded(id, transcript, detectedLanguage, detectedLanguageProbability,
                inputDurationMs, offset(expiresAt));
    }

    @Override
    public void markTtsSucceeded(Long id, Long outputBytes, Long outputDurationMs,
                                 String outputSha256, Instant expiresAt) {
        mapper.markTtsSucceeded(id, outputBytes, outputDurationMs, outputSha256, offset(expiresAt));
    }

    @Override
    public void markFailed(Long id, String errorCode, String errorMessage, Instant expiresAt) {
        mapper.markFailed(id, errorCode, errorMessage, offset(expiresAt));
    }

    @Override
    public void markCancelled(Long id, Instant expiresAt) {
        mapper.markCancelled(id, offset(expiresAt));
    }

    @Override
    public void markExpired(Long id) {
        mapper.markExpired(id);
    }

    private static OffsetDateTime offset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
