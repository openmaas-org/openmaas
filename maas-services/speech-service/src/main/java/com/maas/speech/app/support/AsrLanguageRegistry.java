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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * ASR 语言注册表（唯一事实源：asr-languages.json）。
 *
 * <p>服务目录、语言别名、真实引擎与状态都从这里读取，避免业务层硬编码 zh-CN。</p>
 */
@Component
public class AsrLanguageRegistry {

    private final List<Service> services;
    private final Map<String, Service> byLanguage;
    private final Map<String, Service> byAlias;

    public AsrLanguageRegistry(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("asr-languages.json").getInputStream()) {
            Root root = objectMapper.readValue(input, Root.class);
            if (root.services() == null || root.services().isEmpty()) {
                throw new IllegalStateException("asr-languages.json 不能为空");
            }
            Map<String, Service> languageIndex = new LinkedHashMap<>();
            Map<String, Service> aliasIndex = new LinkedHashMap<>();
            List<Service> loaded = new ArrayList<>();
            for (Service service : root.services()) {
                validate(service);
                String language = normalizeCode(service.language());
                if (languageIndex.putIfAbsent(language, service) != null) {
                    throw new IllegalStateException("重复 ASR 语言: " + service.language());
                }
                for (String alias : service.aliases()) {
                    String key = normalizeCode(alias);
                    if (aliasIndex.putIfAbsent(key, service) != null) {
                        throw new IllegalStateException("重复 ASR 语言别名: " + alias);
                    }
                }
                loaded.add(service);
            }
            this.services = List.copyOf(loaded);
            this.byLanguage = Map.copyOf(languageIndex);
            this.byAlias = Map.copyOf(aliasIndex);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("加载 asr-languages.json 失败", ex);
        }
    }

    /** 全部 ASR 服务（按注册表顺序，包含仅后台可用的隐藏服务）。 */
    public List<Service> services() {
        return services;
    }

    /** 对外可见的 ASR 服务；隐藏项仍可通过显式语言继续提交。 */
    public List<Service> visibleServices() {
        return services.stream().filter(Service::isVisible).toList();
    }

    /** 按语言/别名解析；空值返回默认中文。 */
    public Service resolve(String language) {
        String normalized = normalizeCode(language == null || language.isBlank() ? "zh-CN" : language);
        Service service = byAlias.get(normalized);
        if (service == null) {
            service = byLanguage.get(normalized);
        }
        return service;
    }

    /** 按语言/别名解析；不支持时返回 empty。 */
    public Optional<Service> find(String language) {
        return Optional.ofNullable(resolve(language));
    }

    /** 规范化语言码，仅用于匹配。 */
    public static String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static void validate(Service service) {
        if (service.serviceId() == null || service.serviceId().isBlank()
                || service.language() == null || service.language().isBlank()
                || service.displayName() == null || service.displayName().isBlank()
                || service.engine() == null || service.engine().isBlank()
                || service.engineVersion() == null || service.engineVersion().isBlank()
                || service.modelRevision() == null || service.modelRevision().isBlank()
                || service.status() == null || service.status().isBlank()
                || service.aliases() == null || service.aliases().isEmpty()) {
            throw new IllegalStateException("ASR 语言配置不完整: " + service.serviceId());
        }
    }

    /** 注册表根节点。 */
    public record Root(List<Service> services) {
    }

    /** ASR 服务与引擎元数据。 */
    public record Service(String serviceId, String language, String displayName, String description,
                          String engine, String engineVersion, String modelRevision, String status,
                          int maxAudioSeconds, String group, int order, List<String> aliases,
                          Boolean visible) {

        /** 未配置 visible 时默认可见；仅隐藏显式 false。 */
        public boolean isVisible() {
            return visible == null || visible;
        }
    }
}
