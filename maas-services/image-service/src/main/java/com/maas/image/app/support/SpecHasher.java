/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 规约规范化哈希（ADR-0012 F6）：spec/metadata 划分 + 排序归一化。
 *
 * <p>排除顶层 metadata 与易变字段（created_at/updated_at/...），对对象键排序后 SHA-256。</p>
 */
@Component
public class SpecHasher {

    private static final List<String> VOLATILE_KEYS = List.of(
            "created_at", "createdAt", "updated_at", "updatedAt", "generatedAt",
            "timestamp", "random_tag", "randomTag");

    private final ObjectMapper canonical = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    /** 计算规范化哈希（输入非法返回 null）。 */
    public String hash(String specJson) {
        if (specJson == null || specJson.isBlank()) {
            return null;
        }
        try {
            JsonNode root = canonical.readTree(specJson);
            JsonNode normalized = normalize(root);
            byte[] bytes = canonical.writeValueAsBytes(normalized);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 递归规范化：去顶层 metadata/易变字段，对象键排序。 */
    private JsonNode normalize(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isObject()) {
            ObjectNode out = canonical.createObjectNode();
            TreeSortKeys keys = new TreeSortKeys((ObjectNode) node);
            for (String key : keys.sorted()) {
                if ("metadata".equals(key) || VOLATILE_KEYS.contains(key)) {
                    continue;
                }
                JsonNode child = normalize(node.get(key));
                if (child != null) {
                    out.set(key, child);
                }
            }
            return out;
        }
        if (node.isArray()) {
            var arr = canonical.createArrayNode();
            for (JsonNode child : node) {
                arr.add(normalize(child));
            }
            return arr;
        }
        return node;
    }

    /** 对象键排序辅助。 */
    private record TreeSortKeys(ObjectNode node) {
        List<String> sorted() {
            List<String> keys = new java.util.ArrayList<>();
            Iterator<Map.Entry<String, JsonNode>> it = node.fields();
            while (it.hasNext()) {
                keys.add(it.next().getKey());
            }
            java.util.Collections.sort(keys);
            return keys;
        }
    }
}
