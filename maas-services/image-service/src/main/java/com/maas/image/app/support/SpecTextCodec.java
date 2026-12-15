/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

/**
 * ImageSpec 文本编解码：JSON ↔ YAML 归一化与格式化。
 *
 * <p>规范存储为 JSON；YAML 仅作为编辑/导入导出格式。分层：app/support。</p>
 */
@Component
public class SpecTextCodec {

    private final ObjectMapper objectMapper;
    private final Yaml yaml;

    public SpecTextCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        options.setPrettyFlow(true);
        this.yaml = new Yaml(options);
    }

    /** 是否形似 JSON（以 { 或 [ 开头）。 */
    public boolean looksJson(String text) {
        String t = text == null ? "" : text.trim();
        return t.startsWith("{") || t.startsWith("[");
    }

    /**
     * 任意（JSON/YAML）→ 规范 JSON 文本。
     *
     * @param text 原始文本
     * @return 规范化 JSON
     */
    public String toJson(String text) {
        Object obj = parseAny(text);
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj);
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalArgumentException("JSON 序列化失败: " + ex.getMessage(), ex);
        }
    }

    /**
     * JSON → YAML 文本。
     *
     * @param json 规范 JSON
     * @return YAML
     */
    public String toYaml(String json) {
        Object obj = parseAny(json);
        return yaml.dump(obj);
    }

    /**
     * 解析批量文本为对象列表（JSON 数组 / YAML 列表 / {items:[]} / 单对象）。
     *
     * @param text 原始文本
     * @return 对象列表
     */
    @SuppressWarnings("unchecked")
    public java.util.List<Object> parseList(String text) {
        Object obj = parseAny(text);
        if (obj instanceof java.util.List<?> list) {
            return new java.util.ArrayList<>(list);
        }
        if (obj instanceof java.util.Map<?, ?> map && map.get("items") instanceof java.util.List<?> items) {
            return new java.util.ArrayList<>(items);
        }
        return java.util.List.of(obj);
    }

    /** 解析任意文本为对象（JSON 或 YAML）。 */
    private Object parseAny(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("规约文本为空");
        }
        try {
            if (looksJson(text)) {
                return objectMapper.readValue(text, Object.class);
            }
            Object loaded = yaml.load(text);
            if (loaded == null) {
                throw new IllegalArgumentException("YAML 解析为空");
            }
            return loaded;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalArgumentException("解析失败: " + ex.getMessage(), ex);
        }
    }
}
