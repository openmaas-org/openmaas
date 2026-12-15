/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web;

import com.maas.speech.adapter.web.dto.SpeechJobResponse;
import com.maas.speech.domain.entity.SpeechJob;
import com.maas.speech.domain.vo.SpeechJobStatus;

/** 语音任务领域对象 → 公开响应。 */
public final class SpeechJobWebAssembler {

    private SpeechJobWebAssembler() {
    }

    /** 转换响应；不暴露 bucket/key/engine。 */
    public static SpeechJobResponse toResponse(SpeechJob job) {
        return toResponse(job, null);
    }

    /** 转换响应，可附带解密后的 TTS 原文。 */
    public static SpeechJobResponse toResponse(SpeechJob job, String text) {
        int progress = switch (job.getStatus()) {
            case QUEUED -> 0;
            case RUNNING -> 50;
            default -> 100;
        };
        Double audioSeconds = job.getMode() == com.maas.speech.domain.vo.SpeechMode.TTS
                ? (job.getOutputDurationMs() == null ? null : job.getOutputDurationMs() / 1000.0)
                : (job.getInputDurationMs() == null ? null : job.getInputDurationMs() / 1000.0);
        SpeechJobResponse.Error error = job.getErrorCode() == null ? null
                : new SpeechJobResponse.Error(job.getErrorCode(), job.getErrorMessage());
        SpeechJobResponse.Artifact artifact = job.getArtifactId() == null
                || job.getStatus() != SpeechJobStatus.SUCCEEDED ? null
                : new SpeechJobResponse.Artifact(job.getArtifactId(), job.getOutputFormat(),
                        "audio/wav", "piper".equals(job.getEngineId()) ? 22050 : 24000,
                        job.getOutputDurationMs(), job.getOutputBytes(),
                        true, job.getExpiresAt());
        return new SpeechJobResponse(
                job.getId(),
                job.getMode().wire(),
                job.getStatus().wire(),
                job.getVoiceId(),
                progress,
                0,
                new SpeechJobResponse.Input(job.getInputBytes(), job.getInputDurationMs()),
                new SpeechJobResponse.Result(job.getTranscript(), job.getDetectedLanguage(),
                        job.getDetectedLanguageProbability(), text, audioSeconds),
                artifact,
                error,
                job.getCreatedAt(),
                job.getFinishedAt(),
                job.getExpiresAt());
    }
}
