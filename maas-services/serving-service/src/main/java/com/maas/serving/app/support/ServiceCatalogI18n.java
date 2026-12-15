/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Locale;
import java.util.Map;

/**
 * 模型服务目录 i18n（当前用于 ImageGen 名称/描述）。
 *
 * <p>模板来自 classpath:service-catalog-i18n.json，按请求语言取值并可回退 en-US/zh-CN。</p>
 */
@Component
public class ServiceCatalogI18n {

    private final Map<String, Map<String, String>> bundle;

    public ServiceCatalogI18n(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("service-catalog-i18n.json").getInputStream()) {
            this.bundle = objectMapper.readValue(input, new TypeReference<>() {
            });
        } catch (Exception ex) {
            throw new IllegalStateException("加载 service-catalog-i18n.json 失败", ex);
        }
    }

    /** 图像生成服务名称。 */
    public String imageGenTitle(Locale locale) {
        return template("title", locale, "图像生成");
    }

    /** 图像生成服务描述。 */
    public String imageGenDescription(int maxResolution, Locale locale) {
        return template("desc", locale, "文生图异步任务 · 最大边长 {0}px")
                .replace("{0}", String.valueOf(maxResolution));
    }

    /** 图像生成队列不可用描述。 */
    public String imageGenUnavailable(Locale locale) {
        return template("unavailable", locale, "图像生成队列暂不可用");
    }

    /** 取模板并回退 en-US/zh-CN。 */
    private String template(String key, Locale locale, String fallback) {
        String value = lookup(locale, key);
        if (value == null) value = lookup(Locale.US, key);
        if (value == null) value = lookup(Locale.SIMPLIFIED_CHINESE, key);
        return value == null ? fallback : value;
    }

    /** 按精确 tag → 语言 → 取值。 */
    private String lookup(Locale locale, String key) {
        Map<String, String> exact = bundle.get(locale.toLanguageTag());
        if (exact != null && exact.get(key) != null) return exact.get(key);
        String lang = locale.getLanguage();
        for (Map.Entry<String, Map<String, String>> entry : bundle.entrySet()) {
            if (Locale.forLanguageTag(entry.getKey()).getLanguage().equals(lang)
                    && entry.getValue().get(key) != null) {
                return entry.getValue().get(key);
            }
        }
        return null;
    }
}
