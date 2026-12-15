/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 纯 Java BM25 检索（与 dataset-indexer 产物对齐）。 */
public final class Bm25 {

    private static final Pattern TOKEN =
            Pattern.compile("[0-9a-zA-Z\\p{IsHan}]+");

    private Bm25() {
    }

    /** 分词（小写字母/数字/中文）。 */
    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) { return tokens; }
        Matcher m = TOKEN.matcher(text);
        while (m.find()) { tokens.add(m.group().toLowerCase()); }
        return tokens;
    }

    /** 在索引上检索，返回 [{id, score, snippet}]。 */
    public static List<Map<String, Object>> search(JsonNode index, String query, int topK) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (index == null || !index.has("docs") || !index.get("docs").isArray()) { return out; }
        JsonNode docs = index.get("docs");
        int n = Math.max(1, index.path("docCount").asInt(0));
        double k1 = index.path("k1").asDouble(1.5);
        double b = index.path("b").asDouble(0.75);
        double avgdl = index.path("avgdl").asDouble(1.0);
        if (avgdl <= 0) { avgdl = 1.0; }
        Map<String, Integer> df = new HashMap<>();
        JsonNode dfNode = index.get("df");
        if (dfNode != null && dfNode.isObject()) {
            dfNode.fields().forEachRemaining(e -> df.put(e.getKey(), e.getValue().asInt(0)));
        }
        List<String> terms = tokenize(query);
        if (terms.isEmpty()) { return out; }
        Map<Integer, Double> scores = new HashMap<>();
        for (String term : terms) {
            int termDf = df.getOrDefault(term, 0);
            if (termDf == 0) { continue; }
            double idf = Math.log(1 + (n - termDf + 0.5) / (termDf + 0.5));
            for (JsonNode doc : docs) {
                int f = doc.path("tf").path(term).asInt(0);
                if (f == 0) { continue; }
                int dl = Math.max(1, doc.path("len").asInt(1));
                double denom = f + k1 * (1 - b + b * dl / avgdl);
                scores.merge(doc.path("id").asInt(), idf * f * (k1 + 1) / denom, Double::sum);
            }
        }
        List<Map.Entry<Integer, Double>> ranked = new ArrayList<>(scores.entrySet());
        ranked.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        for (int i = 0; i < Math.min(Math.max(1, topK), ranked.size()); i++) {
            int id = ranked.get(i).getKey();
            JsonNode doc = findById(docs, id);
            String snippet = doc == null ? "" : doc.path("text").asText("");
            Map<String, Object> row = new HashMap<>();
            row.put("id", id);
            row.put("score", Math.round(ranked.get(i).getValue() * 10000.0) / 10000.0);
            row.put("snippet", snippet.length() > 200 ? snippet.substring(0, 200) : snippet);
            out.add(row);
        }
        return out;
    }

    private static JsonNode findById(JsonNode docs, int id) {
        for (JsonNode doc : docs) {
            if (doc.path("id").asInt() == id) { return doc; }
        }
        return null;
    }
}
