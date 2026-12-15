/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * TTS 音色注册表。
 *
 * <p>唯一事实源为 {@code tts-voices.json}；语言、服务 ID、引擎与默认音色均由注册表提供，
 * 业务层不再维护音色白名单或前缀映射。</p>
 */
@Component
public class TtsVoiceRegistry {

    private final List<Service> services;
    private final Map<String, ResolvedVoice> voices;

    /** 加载并校验注册表；启动失败即拒绝提供不完整目录。 */
    public TtsVoiceRegistry(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("tts-voices.json").getInputStream()) {
            Root root = objectMapper.readValue(input, Root.class);
            if (root.services() == null || root.services().isEmpty()) {
                throw new IllegalStateException("tts-voices.json 不能为空");
            }
            Map<String, ResolvedVoice> index = new LinkedHashMap<>();
            List<Service> loaded = new ArrayList<>();
            for (Service service : root.services()) {
                validateService(service);
                loaded.add(service);
                for (Voice voice : service.voices()) {
                    if (index.putIfAbsent(voice.voiceId(), new ResolvedVoice(service, voice)) != null) {
                        throw new IllegalStateException("重复音色: " + voice.voiceId());
                    }
                }
            }
            this.services = List.copyOf(loaded);
            this.voices = Map.copyOf(index);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("加载 tts-voices.json 失败", ex);
        }
    }

    /** 返回全部 TTS 服务目录。 */
    public List<Service> services() {
        return services;
    }

    /** 按音色查找服务与引擎元数据。 */
    public Optional<ResolvedVoice> find(String voiceId) {
        return voiceId == null ? Optional.empty() : Optional.ofNullable(voices.get(voiceId.trim()));
    }

    /** 查询音色；不存在时抛出参数错误。 */
    public ResolvedVoice require(String voiceId) {
        return find(voiceId).orElseThrow(() -> new IllegalArgumentException("不支持的音色: " + voiceId));
    }

    /** 默认音色（目录中第一个默认项，否则第一个）。 */
    public String defaultVoice(String serviceId) {
        return services.stream().filter(service -> service.serviceId().equals(serviceId))
                .flatMap(service -> service.voices().stream())
                .filter(Voice::defaultForLanguage).findFirst()
                .or(() -> services.stream().filter(service -> service.serviceId().equals(serviceId))
                        .flatMap(service -> service.voices().stream()).findFirst())
                .map(Voice::voiceId).orElse(null);
    }

    /** 注册表配置错误时快速失败。 */
    private static void validateService(Service service) {
        if (service.serviceId() == null || service.serviceId().isBlank()
                || service.language() == null || service.language().isBlank()
                || service.voices() == null || service.voices().isEmpty()) {
            throw new IllegalStateException("TTS 服务配置不完整");
        }
        for (Voice voice : service.voices()) {
            if (voice.voiceId() == null || voice.voiceId().isBlank()
                    || voice.engine() == null || voice.engine().isBlank()) {
                throw new IllegalStateException("TTS 音色配置不完整: " + service.serviceId());
            }
        }
    }

    /** 注册表根节点。 */
    public record Root(List<Service> services) {
    }

    /** TTS 服务分组。 */
    public record Service(String serviceId, String language, String displayName, String description,
                          String group, int order, String revisionId, String status, int maxChars,
                          int maxAudioSeconds, List<Voice> voices) {
    }

    /** 单个音色元数据。 */
    public record Voice(String voiceId, String gender, int sampleRate, String engine,
                        String engineVersion, String modelRevision, String quality, String status,
                        String license, boolean commercialUse, boolean defaultForLanguage) {
    }

    /** 音色及其所属服务。 */
    public record ResolvedVoice(Service service, Voice voice) {
    }
}
