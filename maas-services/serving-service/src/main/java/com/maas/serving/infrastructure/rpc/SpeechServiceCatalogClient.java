/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 失败时返回空列表；App Plane 未启用不影响 Core 目录。 */
@Component
public class SpeechServiceCatalogClient {

    private static final Logger log = LoggerFactory.getLogger(SpeechServiceCatalogClient.class);

    private final RestClient client;
    private final ObjectMapper objectMapper;

    public SpeechServiceCatalogClient(
            @Value("${maas.services.speech-uri:http://localhost:8093}") String speechUri,
            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(1));
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.client = RestClient.builder().baseUrl(speechUri).requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    /** 查询语音服务；不可用时返回空。 */
    public List<SpeechService> list(Locale locale) {
        Locale target = locale == null ? Locale.getDefault() : locale;
        try {
            String response = client.get().uri("/internal/speech/services")
                    .header("Accept-Language", target.toLanguageTag())
                    .retrieve().body(String.class);
            JsonNode root = objectMapper.readTree(response);
            JsonNode data = root.path("data");
            if (!data.isArray()) {
                return List.of();
            }
            List<SpeechService> services = new ArrayList<>();
            for (JsonNode item : data) {
                services.add(new SpeechService(item.path("serviceId").asText(),
                        item.path("revisionId").asText(), item.path("displayName").asText(),
                        item.path("description").asText(), item.path("mode").asText(),
                        item.path("status").asText(),
                        objectMapper.convertValue(item.path("voices"),
                                objectMapper.getTypeFactory().constructCollectionType(List.class, String.class)),
                        item.hasNonNull("maxChars") ? item.path("maxChars").asInt() : null,
                        item.hasNonNull("maxAudioSeconds") ? item.path("maxAudioSeconds").asInt() : null,
                        textOrNull(item, "language"), textOrNull(item, "group"),
                        item.hasNonNull("order") ? item.path("order").asInt() : 0,
                        item.path("commercialUse").asBoolean(true)));
            }
            return services;
        } catch (Exception ex) {
            log.debug("[SERVING] speech catalog unavailable: {}", ex.getMessage());
            return List.of();
        }
    }

    /** serving 消费的语音服务元数据。 */
    public record SpeechService(String serviceId, String revisionId, String displayName,
                                String description, String mode, String status,
                                List<String> voices, Integer maxChars, Integer maxAudioSeconds,
                                String language, String group, int order, boolean commercialUse) {
    }

    /** 读取可空文本字段。 */
    private static String textOrNull(JsonNode item, String field) {
        return item.hasNonNull(field) ? item.path(field).asText() : null;
    }
}
