/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.Map;

/** 内部翻译服务客户端。 */
@Component
public class ChatTranslationClient {

    private final RestClient client;

    public ChatTranslationClient(
            @Value("${maas.chat.translation-uri:http://translation-service:8010}") String baseUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.client = RestClient.builder().baseUrl(trim(baseUrl)).requestFactory(factory).build();
    }

    /**
     * 翻译文本。
     *
     * @param text   原文
     * @param source 源语言
     * @param target 目标语言
     * @return 译文和引擎
     */
    public Result translate(String text, String source, String target) {
        RuntimeException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                JsonNode root = client.post().uri("/api/v1/translation/translate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("text", text, "sourceLang", source, "targetLang", target,
                                "mode", "auto", "allowFallback", true))
                        .retrieve().body(JsonNode.class);
                if (root == null || root.path("code").asInt(-1) != 0) {
                    throw new TranslationException(root == null ? "翻译服务返回空"
                            : root.path("message").asText("翻译失败"));
                }
                JsonNode data = root.path("data");
                String translated = data.path("translatedText").asText("");
                if (translated.isBlank()) {
                    throw new TranslationException("翻译结果为空");
                }
                return new Result(translated, data.path("engine").asText("unknown"));
            } catch (TranslationException ex) {
                throw ex;
            } catch (RestClientResponseException ex) {
                last = ex;
                if (ex.getStatusCode().value() < 500 && ex.getStatusCode().value() != 429) {
                    throw new TranslationException("翻译服务返回 " + ex.getStatusCode().value());
                }
            } catch (RuntimeException ex) {
                last = ex;
            }
            if (attempt < 2) {
                sleep(300L * (1L << attempt));
            }
        }
        throw new TranslationException("翻译服务暂不可用: "
                + (last == null ? "unknown" : last.getMessage()));
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new TranslationException("翻译请求被中断");
        }
    }

    private static String trim(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** 翻译结果。 */
    public record Result(String text, String engine) {
    }

    /** 翻译调用异常。 */
    public static class TranslationException extends RuntimeException {
        public TranslationException(String message) {
            super(message);
        }
    }
}
