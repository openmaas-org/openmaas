/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** ImageSpec 两版本差异（递归 JSON 对比，纯函数）。 */
public final class SpecDiff {

    private SpecDiff() {
    }

    /**
     * 差异项。
     *
     * @param path  JSON 路径（如 spec.build.mode）
     * @param left  左侧值
     * @param right 右侧值
     * @param kind  added|removed|changed
     */
    public record Entry(String path, String left, String right, String kind) {
    }

    /**
     * 计算差异。
     *
     * @param a 左（旧）
     * @param b 右（新）
     * @return 差异列表
     */
    public static List<Entry> diff(JsonNode a, JsonNode b) {
        List<Entry> out = new ArrayList<>();
        walk("", a, b, out);
        return out;
    }

    private static void walk(String path, JsonNode a, JsonNode b, List<Entry> out) {
        if (a == null || a.isMissingNode()) {
            if (b != null && !b.isMissingNode()) {
                out.add(new Entry(path, null, text(b), "added"));
            }
            return;
        }
        if (b == null || b.isMissingNode()) {
            out.add(new Entry(path, text(a), null, "removed"));
            return;
        }
        if (a.isObject() && b.isObject()) {
            Set<String> keys = new LinkedHashSet<>();
            a.fieldNames().forEachRemaining(keys::add);
            b.fieldNames().forEachRemaining(keys::add);
            for (String k : keys) {
                walk(path.isEmpty() ? k : path + "." + k, a.get(k), b.get(k), out);
            }
            return;
        }
        if (a.isArray() && b.isArray()) {
            int n = Math.max(a.size(), b.size());
            for (int i = 0; i < n; i++) {
                walk(path + "[" + i + "]", i < a.size() ? a.get(i) : null,
                        i < b.size() ? b.get(i) : null, out);
            }
            return;
        }
        if (!a.equals(b)) {
            out.add(new Entry(path, text(a), text(b), "changed"));
        }
    }

    private static String text(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return node.isValueNode() ? node.asText() : node.toString();
    }
}
