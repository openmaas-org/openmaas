/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.infrastructure.persistence.converter;

import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.vo.SpeechJobStatus;
import com.maas.speech.domain.vo.SpeechMode;
import com.maas.speech.infrastructure.persistence.po.SpeechJobPO;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** SpeechJob 与 SpeechJobPO 转换。 */
public final class SpeechJobConverter {

    private SpeechJobConverter() {
    }

    /** 领域对象 → PO。 */
    public static SpeechJobPO toPo(SpeechJob job) {
        SpeechJobPO po = new SpeechJobPO();
        po.setId(job.getId());
        po.setTenantId(job.getTenantId());
        po.setUserId(job.getUserId());
        po.setServiceId(job.getServiceId());
        po.setRevisionId(job.getRevisionId());
        po.setSource(job.getSource());
        po.setMode(job.getMode().wire());
        po.setStatus(job.getStatus().wire());
        po.setEngineId(job.getEngineId());
        po.setEngineVersion(job.getEngineVersion());
        po.setModelRevision(job.getModelRevision());
        po.setVoiceId(job.getVoiceId());
        po.setSpeed(job.getSpeed());
        po.setLanguage(job.getLanguage());
        po.setDetectedLanguage(job.getDetectedLanguage());
        po.setInputBucket(job.getInputBucket());
        po.setInputObjectKey(job.getInputObjectKey());
        po.setInputFormat(job.getInputFormat());
        po.setInputBytes(job.getInputBytes());
        po.setInputDurationMs(job.getInputDurationMs());
        po.setTtsTextCipher(job.getTtsTextCipher());
        po.setTextSha256(job.getTextSha256());
        po.setTextChars(job.getTextChars());
        po.setReservedAudioSeconds(job.getReservedAudioSeconds());
        po.setTranscript(job.getTranscript());
        po.setOutputBucket(job.getOutputBucket());
        po.setOutputObjectKey(job.getOutputObjectKey());
        po.setOutputFormat(job.getOutputFormat());
        po.setOutputBytes(job.getOutputBytes());
        po.setOutputDurationMs(job.getOutputDurationMs());
        po.setOutputSha256(job.getOutputSha256());
        po.setArtifactId(job.getArtifactId());
        po.setErrorCode(job.getErrorCode());
        po.setErrorMessage(job.getErrorMessage());
        po.setIdempotencyKey(job.getIdempotencyKey());
        po.setRequestId(job.getRequestId());
        po.setTraceId(job.getTraceId());
        po.setWorkerId(job.getWorkerId());
        po.setWorkerJobId(job.getWorkerJobId());
        po.setLeaseUntil(toOffset(job.getLeaseUntil()));
        po.setAttempts(job.getAttempts());
        po.setExpiresAt(toOffset(job.getExpiresAt()));
        po.setCreatedAt(toOffset(job.getCreatedAt()));
        po.setStartedAt(toOffset(job.getStartedAt()));
        po.setFinishedAt(toOffset(job.getFinishedAt()));
        po.setUpdatedAt(toOffset(job.getUpdatedAt()));
        po.setVersion(job.getVersion());
        return po;
    }

    /** PO → 领域对象。 */
    public static SpeechJob toDomain(SpeechJobPO po) {
        if (po == null) {
            return null;
        }
        SpeechJob job;
        if (SpeechMode.TTS.wire().equals(po.getMode())) {
            job = SpeechJob.queuedTts(po.getId(), po.getTenantId(), po.getUserId(),
                    po.getServiceId(), po.getRevisionId(), po.getSource(), po.getEngineId(),
                    po.getEngineVersion(), po.getModelRevision(), po.getVoiceId(), po.getLanguage(),
                    po.getSpeed(), po.getTtsTextCipher(),
                    po.getTextSha256(), po.getTextChars() == null ? 0 : po.getTextChars(),
                    po.getReservedAudioSeconds() == null ? 0 : po.getReservedAudioSeconds(),
                    po.getOutputBucket(),
                    po.getOutputObjectKey(), po.getArtifactId() == null ? 0 : po.getArtifactId(),
                    po.getIdempotencyKey(), po.getRequestId(), po.getTraceId(),
                    toInstant(po.getCreatedAt()), toInstant(po.getExpiresAt()));
        } else if (SpeechMode.ASR.wire().equals(po.getMode())) {
            job = SpeechJob.queuedAsr(po.getId(), po.getTenantId(), po.getUserId(),
                    po.getServiceId(), po.getRevisionId(), po.getSource(), po.getEngineId(),
                    po.getEngineVersion(), po.getModelRevision(), po.getLanguage(), po.getInputBucket(),
                    po.getInputObjectKey(), po.getInputFormat(),
                    po.getInputBytes() == null ? 0 : po.getInputBytes(),
                    po.getIdempotencyKey(), po.getRequestId(), po.getTraceId(),
                    toInstant(po.getCreatedAt()), toInstant(po.getExpiresAt()));
        } else {
            throw new IllegalStateException("unsupported speech mode: " + po.getMode());
        }
        job.applyPersisted(SpeechJobStatus.fromWire(po.getStatus()), po.getWorkerId(),
                po.getWorkerJobId(), toInstant(po.getLeaseUntil()),
                po.getAttempts() == null ? 0 : po.getAttempts(), po.getTranscript(),
                po.getDetectedLanguage(), po.getDetectedLanguageProbability(),
                po.getInputDurationMs(),
                po.getErrorCode(), po.getErrorMessage(),
                toInstant(po.getExpiresAt()), toInstant(po.getStartedAt()),
                toInstant(po.getFinishedAt()), toInstant(po.getUpdatedAt()),
                po.getVersion() == null ? 0 : po.getVersion());
        job.applyPersistedDetails(po.getVoiceId(), po.getSpeed(), po.getTtsTextCipher(),
                po.getTextSha256(), po.getTextChars(), po.getReservedAudioSeconds(), po.getOutputBucket(),
                po.getOutputObjectKey(),
                po.getOutputFormat(), po.getOutputBytes(), po.getOutputDurationMs(),
                po.getOutputSha256(), po.getArtifactId());
        return job;
    }

    private static OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
