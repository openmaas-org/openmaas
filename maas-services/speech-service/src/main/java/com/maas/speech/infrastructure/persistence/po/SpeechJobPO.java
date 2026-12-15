/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 语音任务持久化对象（speech_job）。 */
@TableName("speech_job")
public class SpeechJobPO {

    @TableId(type = IdType.INPUT)
    private Long id;
    private Long tenantId;
    private String userId;
    private String serviceId;
    private String revisionId;
    private String source;
    private String mode;
    private String status;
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
    private Integer reservedAudioSeconds;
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
    private OffsetDateTime leaseUntil;
    private Integer attempts;
    private OffsetDateTime expiresAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime finishedAt;
    private OffsetDateTime updatedAt;
    @Version
    private Integer version;
    @TableLogic
    private Integer deleted;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getServiceId() { return serviceId; }
    public void setServiceId(String serviceId) { this.serviceId = serviceId; }
    public String getRevisionId() { return revisionId; }
    public void setRevisionId(String revisionId) { this.revisionId = revisionId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getEngineId() { return engineId; }
    public void setEngineId(String engineId) { this.engineId = engineId; }
    public String getEngineVersion() { return engineVersion; }
    public void setEngineVersion(String engineVersion) { this.engineVersion = engineVersion; }
    public String getModelRevision() { return modelRevision; }
    public void setModelRevision(String modelRevision) { this.modelRevision = modelRevision; }
    public String getVoiceId() { return voiceId; }
    public void setVoiceId(String voiceId) { this.voiceId = voiceId; }
    public BigDecimal getSpeed() { return speed; }
    public void setSpeed(BigDecimal speed) { this.speed = speed; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public String getDetectedLanguage() { return detectedLanguage; }
    public void setDetectedLanguage(String detectedLanguage) { this.detectedLanguage = detectedLanguage; }
    public Double getDetectedLanguageProbability() { return detectedLanguageProbability; }
    public void setDetectedLanguageProbability(Double detectedLanguageProbability) { this.detectedLanguageProbability = detectedLanguageProbability; }
    public String getInputBucket() { return inputBucket; }
    public void setInputBucket(String inputBucket) { this.inputBucket = inputBucket; }
    public String getInputObjectKey() { return inputObjectKey; }
    public void setInputObjectKey(String inputObjectKey) { this.inputObjectKey = inputObjectKey; }
    public String getInputFormat() { return inputFormat; }
    public void setInputFormat(String inputFormat) { this.inputFormat = inputFormat; }
    public Long getInputBytes() { return inputBytes; }
    public void setInputBytes(Long inputBytes) { this.inputBytes = inputBytes; }
    public Long getInputDurationMs() { return inputDurationMs; }
    public void setInputDurationMs(Long inputDurationMs) { this.inputDurationMs = inputDurationMs; }
    public String getTtsTextCipher() { return ttsTextCipher; }
    public void setTtsTextCipher(String ttsTextCipher) { this.ttsTextCipher = ttsTextCipher; }
    public String getTextSha256() { return textSha256; }
    public void setTextSha256(String textSha256) { this.textSha256 = textSha256; }
    public Integer getTextChars() { return textChars; }
    public void setTextChars(Integer textChars) { this.textChars = textChars; }
    public Integer getReservedAudioSeconds() { return reservedAudioSeconds; }
    public void setReservedAudioSeconds(Integer reservedAudioSeconds) { this.reservedAudioSeconds = reservedAudioSeconds; }
    public String getTranscript() { return transcript; }
    public void setTranscript(String transcript) { this.transcript = transcript; }
    public String getOutputBucket() { return outputBucket; }
    public void setOutputBucket(String outputBucket) { this.outputBucket = outputBucket; }
    public String getOutputObjectKey() { return outputObjectKey; }
    public void setOutputObjectKey(String outputObjectKey) { this.outputObjectKey = outputObjectKey; }
    public String getOutputFormat() { return outputFormat; }
    public void setOutputFormat(String outputFormat) { this.outputFormat = outputFormat; }
    public Long getOutputBytes() { return outputBytes; }
    public void setOutputBytes(Long outputBytes) { this.outputBytes = outputBytes; }
    public Long getOutputDurationMs() { return outputDurationMs; }
    public void setOutputDurationMs(Long outputDurationMs) { this.outputDurationMs = outputDurationMs; }
    public String getOutputSha256() { return outputSha256; }
    public void setOutputSha256(String outputSha256) { this.outputSha256 = outputSha256; }
    public Long getArtifactId() { return artifactId; }
    public void setArtifactId(Long artifactId) { this.artifactId = artifactId; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getWorkerId() { return workerId; }
    public void setWorkerId(String workerId) { this.workerId = workerId; }
    public String getWorkerJobId() { return workerJobId; }
    public void setWorkerJobId(String workerJobId) { this.workerJobId = workerJobId; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(OffsetDateTime leaseUntil) { this.leaseUntil = leaseUntil; }
    public Integer getAttempts() { return attempts; }
    public void setAttempts(Integer attempts) { this.attempts = attempts; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(OffsetDateTime finishedAt) { this.finishedAt = finishedAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }
    public Integer getDeleted() { return deleted; }
    public void setDeleted(Integer deleted) { this.deleted = deleted; }
}
