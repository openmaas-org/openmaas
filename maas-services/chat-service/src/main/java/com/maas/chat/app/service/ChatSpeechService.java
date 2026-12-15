/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.text.BreakIterator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** speech-service 客户端：ASR/TTS 提交、轮询与产物下载。 */
@Service
public class ChatSpeechService {

    private static final int TTS_MAX_CHARS = 180;
    private static final long ASR_TIMEOUT_MS = 60_000L;
    private static final long TTS_TIMEOUT_MS = 180_000L;

    private final RestClient client;

    public ChatSpeechService(@Value("${maas.chat.speech-uri:http://speech-service:8093}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(180));
        this.client = RestClient.builder()
                .baseUrl(trim(baseUrl))
                .requestFactory(factory)
                .build();
    }

    /**
     * 提交并等待 ASR。
     *
     * @param audio         音频字节
     * @param filename      文件名
     * @param contentType   内容类型
     * @param language      识别语言
     * @param tenantId      租户 ID
     * @param userId        用户 ID
     * @param idempotencyKey 幂等键
     * @return 转写文本
     */
    public String transcribe(byte[] audio, String filename, String contentType,
                             String language, long tenantId, long userId, String idempotencyKey) {
        MultipartBodyBuilder multipart = new MultipartBodyBuilder();
        multipart.part("file", new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return filename;
            }
        }).contentType(MediaType.parseMediaType(contentType));
        JsonNode created = client.post()
                .uri(uri -> uri.path("/api/v1/speech/asr/jobs")
                        .queryParam("language", language == null || language.isBlank()
                                ? "zh-CN" : language)
                        .queryParam("idempotencyKey", idempotencyKey)
                        .queryParam("source", "chat")
                        .build())
                .headers(headers -> serviceHeaders(headers::set, tenantId, userId))
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipart.build())
                .retrieve()
                .body(JsonNode.class);
        long jobId = jobId(created, "语音识别任务提交失败");
        JsonNode data = await(jobId, ASR_TIMEOUT_MS, tenantId, userId, "语音识别");
        String transcript = data.path("result").path("transcript").asText("");
        if (transcript.isBlank()) {
            throw new ChatSpeechException("未识别到有效语音");
        }
        return transcript;
    }

    /**
     * 合成 TTS（按句切分，顺序合成）。
     *
     * @param text       回复文本
     * @param voiceId    音色
     * @param speed      语速
     * @param tenantId   租户 ID
     * @param userId     用户 ID
     * @param messageId  助手消息 ID
     * @return 音频分段
     */
    public List<TtsAudio> synthesize(String text, String voiceId, BigDecimal speed,
                                     long tenantId, long userId, long messageId) {
        List<TtsAudio> result = new ArrayList<>();
        List<String> segments = splitForTts(text);
        for (int i = 0; i < segments.size(); i++) {
            result.add(synthesizeSegment(segments.get(i), voiceId, speed, tenantId, userId,
                    messageId, i));
        }
        return result;
    }

    private TtsAudio synthesizeSegment(String text, String voiceId, BigDecimal speed,
                                       long tenantId, long userId, long messageId, int index) {
        String variant = Integer.toUnsignedString(
                (voiceId + "|" + speed + "|" + text).hashCode(), 36);
        String key = "chat-" + messageId + "-" + variant + "-" + index;
        JsonNode created = client.post()
                .uri("/api/v1/speech/tts/jobs")
                .headers(headers -> serviceHeaders(headers::set, tenantId, userId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text, "voiceId", voiceId, "speed", speed,
                        "idempotencyKey", key, "source", "chat"))
                .retrieve()
                .body(JsonNode.class);
        long jobId = jobId(created, "语音合成任务提交失败");
        JsonNode data = await(jobId, TTS_TIMEOUT_MS, tenantId, userId, "语音合成");
        JsonNode artifact = data.path("artifact");
        long artifactId = artifact.path("artifactId").asLong();
        long durationMs = artifact.path("durationMs").asLong(0);
        if (artifactId <= 0) {
            throw new ChatSpeechException("语音产物缺失");
        }
        byte[] audio = client.get()
                .uri("/api/v1/speech/artifacts/{id}", artifactId)
                .headers(headers -> serviceHeaders(headers::set, tenantId, userId))
                .retrieve()
                .body(byte[].class);
        if (audio == null || audio.length == 0) {
            throw new ChatSpeechException("语音产物为空");
        }
        return new TtsAudio(index, jobId, audio, durationMs);
    }

    private JsonNode await(long jobId, long timeoutMs, long tenantId, long userId, String label) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            JsonNode root = client.get()
                    .uri("/api/v1/speech/jobs/{id}", jobId)
                    .headers(headers -> serviceHeaders(headers::set, tenantId, userId))
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode data = data(root);
            String status = data.path("status").asText("");
            if ("succeeded".equals(status)) {
                return data;
            }
            if ("failed".equals(status) || "cancelled".equals(status) || "expired".equals(status)) {
                String message = data.path("error").path("message").asText(label + "失败");
                throw new ChatSpeechException(message);
            }
            sleep(500);
        }
        throw new ChatSpeechException(label + "超时");
    }

    private long jobId(JsonNode root, String fallback) {
        JsonNode data = data(root);
        long id = data.path("jobId").asLong(0);
        if (id <= 0) {
            String message = data.path("error").path("message").asText(fallback);
            throw new ChatSpeechException(message);
        }
        return id;
    }

    private JsonNode data(JsonNode root) {
        if (root == null) {
            throw new ChatSpeechException("语音服务无响应");
        }
        if (root.path("code").asInt(0) != 0) {
            throw new ChatSpeechException(root.path("message").asText("语音服务调用失败"));
        }
        return root.path("data");
    }

    private void serviceHeaders(java.util.function.BiConsumer<String, String> setter,
                                long tenantId, long userId) {
        setter.accept("X-User-Id", String.valueOf(userId));
        setter.accept("X-Tenant-Id", String.valueOf(tenantId));
    }

    /**
     * 按句切分，单段不超过 180 字。
     *
     * @param text 原文
     * @return 分段
     */
    static List<String> splitForTts(String text) {
        String normalized = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        List<String> result = new ArrayList<>();
        if (normalized.isEmpty()) {
            return result;
        }
        StringBuilder current = new StringBuilder();
        for (String clause : normalized.split("(?<=[。！？；!?;，,、：:])")) {
            if (clause.isEmpty()) {
                continue;
            }
            String rest = clause;
            while (rest.length() > TTS_MAX_CHARS) {
                int cut = bestCut(rest);
                flush(result, current);
                result.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            if (current.length() + rest.length() > TTS_MAX_CHARS) {
                flush(result, current);
            }
            current.append(rest);
        }
        flush(result, current);
        return result;
    }

    private static int bestCut(String value) {
        BreakIterator iterator = BreakIterator.getWordInstance(Locale.CHINA);
        iterator.setText(value);
        int boundary = iterator.first();
        int next = iterator.next();
        while (next != BreakIterator.DONE && next <= TTS_MAX_CHARS) {
            boundary = next;
            next = iterator.next();
        }
        return boundary > TTS_MAX_CHARS / 2 ? boundary : TTS_MAX_CHARS;
    }

    private static void flush(List<String> result, StringBuilder current) {
        if (!current.isEmpty()) {
            result.add(current.toString());
            current.setLength(0);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ChatSpeechException("语音任务被中断");
        }
    }

    private static String trim(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** TTS 分段音频。 */
    public record TtsAudio(int index, long jobId, byte[] bytes, long durationMs) {
    }

    /** 语音调用异常。 */
    public static class ChatSpeechException extends RuntimeException {
        public ChatSpeechException(String message) {
            super(message);
        }
    }
}
