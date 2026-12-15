/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.domain.entity;

import com.maas.speech.domain.vo.SpeechJobStatus;
import com.maas.speech.domain.vo.SpeechMode;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 语音任务领域实体。
 *
 * <p>分层：domain。只表达状态与业务规则，不依赖 Spring/MyBatis/MinIO。</p>
 */
public class SpeechJob {

    private Long id;
    private long tenantId;
    private String userId;
    private String serviceId;
    private String revisionId;
    private String source;
    private SpeechMode mode;
    private SpeechJobStatus status;
    private String engineId;
    private String engineVersion;
    private String modelRevision;
    private String voiceId;
    private BigDecimal speed;
    private String language;
    private String detectedLanguage;
    private Double detectedLanguageProbability;
    private String inputBucket;
    private String inputObjectKey;
    private String inputFormat;
    private Long inputBytes;
    private Long inputDurationMs;
    private String ttsTextCipher;
    private String textSha256;
    private Integer textChars;
    private int reservedAudioSeconds;
    private String transcript;
    private String outputBucket;
    private String outputObjectKey;
    private String outputFormat;
    private Long outputBytes;
    private Long outputDurationMs;
    private String outputSha256;
    private Long artifactId;
    private String errorCode;
    private String errorMessage;
    private String idempotencyKey;
    private String requestId;
    private String traceId;
    private String workerId;
    private String workerJobId;
    private Instant leaseUntil;
    private int attempts;
    private Instant expiresAt;
    private Instant createdAt;
    private Instant startedAt;
    private Instant finishedAt;
    private Instant updatedAt;
    private int version;

    /** 创建 ASR 排队任务。 */
    public static SpeechJob queuedAsr(Long id, long tenantId, String userId, String serviceId,
                                      String revisionId, String source, String engineId,
                                      String engineVersion, String modelRevision, String language,
                                      String inputBucket,
                                      String inputObjectKey, String inputFormat, long inputBytes,
                                      String idempotencyKey, String requestId, String traceId,
                                      Instant createdAt, Instant expiresAt) {
        SpeechJob job = new SpeechJob();
        job.id = id;
        job.tenantId = tenantId;
        job.userId = userId;
        job.serviceId = serviceId;
        job.revisionId = revisionId;
        job.source = source;
        job.mode = SpeechMode.ASR;
        job.status = SpeechJobStatus.QUEUED;
        job.engineId = engineId;
        job.engineVersion = engineVersion;
        job.modelRevision = modelRevision;
        job.language = language;
        job.inputBucket = inputBucket;
        job.inputObjectKey = inputObjectKey;
        job.inputFormat = inputFormat;
        job.inputBytes = inputBytes;
        job.idempotencyKey = idempotencyKey;
        job.requestId = requestId;
        job.traceId = traceId;
        job.createdAt = createdAt;
        job.updatedAt = createdAt;
        job.expiresAt = expiresAt;
        return job;
    }

    /** 创建 TTS 排队任务；原文加密保存，另存 sha256/长度。 */
    public static SpeechJob queuedTts(Long id, long tenantId, String userId, String serviceId,
                                      String revisionId, String source, String engineId,
                                      String engineVersion,
                                      String modelRevision, String voiceId, String language,
                                      BigDecimal speed,
                                      String ttsTextCipher, String textSha256,
                                      int textChars, int reservedAudioSeconds,
                                      String outputBucket,
                                      String outputObjectKey, long artifactId, String idempotencyKey,
                                      String requestId, String traceId, Instant createdAt,
                                      Instant expiresAt) {
        SpeechJob job = new SpeechJob();
        job.id = id;
        job.tenantId = tenantId;
        job.userId = userId;
        job.serviceId = serviceId;
        job.revisionId = revisionId;
        job.source = source;
        job.mode = SpeechMode.TTS;
        job.status = SpeechJobStatus.QUEUED;
        job.engineId = engineId;
        job.engineVersion = engineVersion;
        job.modelRevision = modelRevision;
        job.voiceId = voiceId;
        job.speed = speed;
        job.language = language;
        job.ttsTextCipher = ttsTextCipher;
        job.textSha256 = textSha256;
        job.textChars = textChars;
        job.reservedAudioSeconds = reservedAudioSeconds;
        job.outputBucket = outputBucket;
        job.outputObjectKey = outputObjectKey;
        job.outputFormat = "wav";
        job.artifactId = artifactId;
        job.idempotencyKey = idempotencyKey;
        job.requestId = requestId;
        job.traceId = traceId;
        job.createdAt = createdAt;
        job.updatedAt = createdAt;
        job.expiresAt = expiresAt;
        return job;
    }

    /** 标记任务被 worker 领取。 */
    public void markRunning(String workerId, String workerJobId, Instant leaseUntil, Instant now) {
        requireStatus(SpeechJobStatus.QUEUED);
        this.status = SpeechJobStatus.RUNNING;
        this.workerId = workerId;
        this.workerJobId = workerJobId;
        this.leaseUntil = leaseUntil;
        this.startedAt = startedAt == null ? now : startedAt;
        this.updatedAt = now;
        this.version++;
    }

    /** 标记转写成功；输入对象由服务层负责删除后清空引用。 */
    public void markSucceeded(String transcript, String detectedLanguage,
                              Double detectedLanguageProbability, Long inputDurationMs,
                              Instant now, Instant expiresAt) {
        requireStatus(SpeechJobStatus.RUNNING);
        this.status = SpeechJobStatus.SUCCEEDED;
        this.transcript = transcript;
        this.detectedLanguage = detectedLanguage;
        this.detectedLanguageProbability = detectedLanguageProbability;
        this.inputDurationMs = inputDurationMs;
        this.finishedAt = now;
        this.updatedAt = now;
        this.expiresAt = expiresAt;
        this.version++;
    }

    /** 标记 TTS 成功并写入产物元数据。 */
    public void markTtsSucceeded(long outputBytes, long outputDurationMs, String outputSha256,
                                 Instant now, Instant expiresAt) {
        requireStatus(SpeechJobStatus.RUNNING);
        this.status = SpeechJobStatus.SUCCEEDED;
        this.outputBytes = outputBytes;
        this.outputDurationMs = outputDurationMs;
        this.outputSha256 = outputSha256;
        this.finishedAt = now;
        this.updatedAt = now;
        this.expiresAt = expiresAt;
        this.version++;
    }

    /** 标记失败。 */
    public void markFailed(String errorCode, String errorMessage, Instant now, Instant expiresAt) {
        if (status == null || status.terminal()) {
            return;
        }
        this.status = SpeechJobStatus.FAILED;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.finishedAt = now;
        this.updatedAt = now;
        this.expiresAt = expiresAt;
        this.version++;
    }

    /** 标记取消。 */
    public void markCancelled(Instant now, Instant expiresAt) {
        if (status == null || status.terminal()) {
            return;
        }
        this.status = SpeechJobStatus.CANCELLED;
        this.finishedAt = now;
        this.updatedAt = now;
        this.expiresAt = expiresAt;
        this.version++;
    }

    /** 清空输入对象引用。 */
    public void clearInput() {
        this.inputBucket = null;
        this.inputObjectKey = null;
    }

    /** 恢复 TTS 专属字段；仅供 infrastructure 转换使用。 */
    public void applyPersistedDetails(String voiceId, BigDecimal speed, String ttsTextCipher,
                                      String textSha256, Integer textChars, Integer reservedAudioSeconds,
                                      String outputBucket, String outputObjectKey,
                                      String outputFormat, Long outputBytes, Long outputDurationMs,
                                      String outputSha256, Long artifactId) {
        this.voiceId = voiceId;
        this.speed = speed;
        this.ttsTextCipher = ttsTextCipher;
        this.textSha256 = textSha256;
        this.textChars = textChars;
        this.reservedAudioSeconds = reservedAudioSeconds == null ? 0 : reservedAudioSeconds;
        this.outputBucket = outputBucket;
        this.outputObjectKey = outputObjectKey;
        this.outputFormat = outputFormat;
        this.outputBytes = outputBytes;
        this.outputDurationMs = outputDurationMs;
        this.outputSha256 = outputSha256;
        this.artifactId = artifactId;
    }

    /** 从持久化状态恢复；仅供 infrastructure 转换使用。 */
    public void applyPersisted(SpeechJobStatus status, String workerId, String workerJobId,
                               Instant leaseUntil, int attempts, String transcript,
                               String detectedLanguage, Double detectedLanguageProbability,
                               Long inputDurationMs, String errorCode, String errorMessage,
                               Instant expiresAt, Instant startedAt, Instant finishedAt,
                               Instant updatedAt, int version) {
        this.status = status;
        this.workerId = workerId;
        this.workerJobId = workerJobId;
        this.leaseUntil = leaseUntil;
        this.attempts = attempts;
        this.transcript = transcript;
        this.detectedLanguage = detectedLanguage;
        this.detectedLanguageProbability = detectedLanguageProbability;
        this.inputDurationMs = inputDurationMs;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.expiresAt = expiresAt;
        this.startedAt = startedAt;
        this.finishedAt = finishedAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    /** 校验当前状态。 */
    private void requireStatus(SpeechJobStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("job status is " + status + ", expected " + expected);
        }
    }

    public Long getId() {
        return id;
    }

    public long getTenantId() {
        return tenantId;
    }

    public String getUserId() {
        return userId;
    }

    public String getServiceId() {
        return serviceId;
    }

    public String getRevisionId() {
        return revisionId;
    }

    public String getSource() {
        return source;
    }

    public SpeechMode getMode() {
        return mode;
    }

    public SpeechJobStatus getStatus() {
        return status;
    }

    public String getEngineId() {
        return engineId;
    }

    public String getEngineVersion() {
        return engineVersion;
    }

    public String getModelRevision() {
        return modelRevision;
    }

    public String getVoiceId() {
        return voiceId;
    }

    public BigDecimal getSpeed() {
        return speed;
    }

    public String getLanguage() {
        return language;
    }

    public String getDetectedLanguage() {
        return detectedLanguage;
    }

    public Double getDetectedLanguageProbability() {
        return detectedLanguageProbability;
    }

    public String getInputBucket() {
        return inputBucket;
    }

    public String getInputObjectKey() {
        return inputObjectKey;
    }

    public String getInputFormat() {
        return inputFormat;
    }

    public Long getInputBytes() {
        return inputBytes;
    }

    public Long getInputDurationMs() {
        return inputDurationMs;
    }

    public String getTtsTextCipher() {
        return ttsTextCipher;
    }

    public String getTextSha256() {
        return textSha256;
    }

    public Integer getTextChars() {
        return textChars;
    }

    public int getReservedAudioSeconds() {
        return reservedAudioSeconds;
    }

    public String getTranscript() {
        return transcript;
    }

    public String getOutputBucket() {
        return outputBucket;
    }

    public String getOutputObjectKey() {
        return outputObjectKey;
    }

    public String getOutputFormat() {
        return outputFormat;
    }

    public Long getOutputBytes() {
        return outputBytes;
    }

    public Long getOutputDurationMs() {
        return outputDurationMs;
    }

    public String getOutputSha256() {
        return outputSha256;
    }

    public Long getArtifactId() {
        return artifactId;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestId() {
        return requestId;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getWorkerId() {
        return workerId;
    }

    public String getWorkerJobId() {
        return workerJobId;
    }

    public Instant getLeaseUntil() {
        return leaseUntil;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getVersion() {
        return version;
    }
}
