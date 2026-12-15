/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.adapter.web.dto;

import java.time.Instant;

/** 语音任务公开响应。 */
public record SpeechJobResponse(
        Long jobId,
        String mode,
        String status,
        String voiceId,
        int progress,
        int queuePosition,
        Input input,
        Result result,
        Artifact artifact,
        Error error,
        Instant createdAt,
        Instant finishedAt,
        Instant expiresAt) {

    /** 输入摘要；ASR 不返回原始音频。 */
    public record Input(Long bytes, Long durationMs) {
    }

    /** 结果摘要；TTS 原文仅在本人历史/详情返回。 */
    public record Result(String transcript, String detectedLanguage,
                         Double detectedLanguageProbability, String text,
                         Double audioSeconds) {
    }

    /** TTS 音频产物；ASR 为空。 */
    public record Artifact(Long artifactId, String format, String contentType, int sampleRate,
                           Long durationMs, Long bytes, boolean synthetic, Instant expiresAt) {
    }

    /** 安全错误摘要。 */
    public record Error(String code, String message) {
    }
}
