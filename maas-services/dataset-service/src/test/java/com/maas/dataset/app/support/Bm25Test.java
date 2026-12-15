/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 纯 Java BM25 检索测试。 */
class Bm25Test {

    @Test
    void tokenizeHandlesLatinAndHan() {
        assertTrue(Bm25.tokenize("Hello 世界 123").containsAll(List.of("hello", "世界", "123")));
    }

    @Test
    void searchRanksMatchingDocs() throws Exception {
        String indexJson = "{\"k1\":1.5,\"b\":0.75,\"docCount\":3,\"avgdl\":2.0,"
                + "\"df\":{\"cat\":2,\"dog\":1},"
                + "\"docs\":["
                + "{\"id\":0,\"len\":2,\"tf\":{\"cat\":1,\"sat\":1},\"text\":\"cat sat\"},"
                + "{\"id\":1,\"len\":1,\"tf\":{\"dog\":1},\"text\":\"dog\"},"
                + "{\"id\":2,\"len\":1,\"tf\":{\"cat\":1},\"text\":\"cat\"}]}";
        var index = new ObjectMapper().readTree(indexJson);
        List<Map<String, Object>> hits = Bm25.search(index, "cat", 3);
        assertFalse(hits.isEmpty());
        assertTrue(hits.get(0).get("id").equals(0) || hits.get(0).get("id").equals(2));
        assertEquals(2, hits.size());
    }
}
