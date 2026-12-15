/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.Locale;
import java.util.Map;

/**
 * 语音目录 i18n：按请求语言合成服务名称/描述。
 *
 * <p>模板来自 classpath:speech-catalog-i18n.json；语言显示名用 {@link Locale#getDisplayLanguage(Locale)}。</p>
 */
@Component
public class SpeechCatalogI18n {

    private final Map<String, Map<String, String>> bundle;

    public SpeechCatalogI18n(ObjectMapper objectMapper) {
        try (InputStream input = new ClassPathResource("speech-catalog-i18n.json").getInputStream()) {
            this.bundle = objectMapper.readValue(input, new TypeReference<>() {
            });
        } catch (Exception ex) {
            throw new IllegalStateException("加载 speech-catalog-i18n.json 失败", ex);
        }
    }

    /** ASR 服务名称。 */
    public String asrName(String language, Locale locale, String fallback) {
        if (isAuto(language)) {
            return template("asrAutoName", locale, fallback);
        }
        String lang = languageName(language, locale);
        return lang == null ? fallback : format(template("asrName", locale, "{0}"), lang);
    }

    /** ASR 服务描述。 */
    public String asrDesc(String language, String engine, Locale locale, String fallback) {
        if (isAuto(language)) {
            return template("asrAutoDesc", locale, fallback);
        }
        String lang = languageName(language, locale);
        if (lang == null) {
            return fallback;
        }
        String eng = engineLabel(engine);
        return eng == null
                ? format(template("asrDescPlain", locale, "{0}"), lang)
                : format(template("asrDesc", locale, "{0} ({1})"), lang, eng);
    }

    /** TTS 服务名称。 */
    public String ttsName(String language, Locale locale, String fallback) {
        String lang = languageName(language, locale);
        return lang == null ? fallback : format(template("ttsName", locale, "{0}"), lang);
    }

    /** TTS 服务描述。 */
    public String ttsDesc(String language, String engine, Locale locale, String fallback) {
        String lang = languageName(language, locale);
        if (lang == null) {
            return fallback;
        }
        String eng = engineLabel(engine);
        return eng == null
                ? format(template("ttsDescPlain", locale, "{0}"), lang)
                : format(template("ttsDesc", locale, "{0} ({1})"), lang, eng);
    }

    /** 是否自动识别语言。 */
    private boolean isAuto(String language) {
        return language == null || language.isBlank() || "auto".equalsIgnoreCase(language.trim());
    }

    /** 语言码 → 当前语言显示名；无法解析时返回 null（由调用方回退原文）。 */
    private String languageName(String language, Locale locale) {
        if (language == null || language.isBlank()) {
            return null;
        }
        try {
            Locale target = Locale.forLanguageTag(language);
            String name = target.getDisplayLanguage(locale);
            if (name != null && !name.isBlank() && !name.equalsIgnoreCase(language)) {
                return name;
            }
        } catch (Exception ignored) {
            // 回退原文
        }
        return null;
    }

    /** 引擎品牌名。 */
    private String engineLabel(String engine) {
        if (engine == null || engine.isBlank()) {
            return null;
        }
        String low = engine.toLowerCase(Locale.ROOT);
        if (low.contains("sensevoice")) return "SenseVoice";
        if (low.contains("piper")) return "Piper";
        if (low.contains("kokoro")) return "Kokoro";
        if (low.contains("whisper")) return "Whisper";
        if (low.contains("funasr")) return "FunASR";
        return engine;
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
        String tag = locale.toLanguageTag();
        Map<String, String> exact = bundle.get(tag);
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

    /** 简单占位符替换，避免 MessageFormat 对单引号的特殊处理。 */
    private String format(String pattern, Object... args) {
        String out = pattern;
        for (int i = 0; i < args.length; i++) {
            out = out.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return out;
    }
}
