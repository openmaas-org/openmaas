/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.service.ModelMetadataExtractor;
import com.maas.basemodel.domain.entity.BaseModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** config.json 元数据提取单测。 */
class ModelMetadataExtractorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CFG = """
            {"num_hidden_layers":28,"num_attention_heads":28,"num_key_value_heads":4,
             "hidden_size":3584,"max_position_embeddings":32768,"torch_dtype":"bfloat16"}""";

    @Test
    void parsesConfigFields() {
        ModelMetadataExtractor ex = new ModelMetadataExtractor(uri -> CFG, MAPPER);
        var m = ex.parse(CFG);
        assertEquals(28, m.numLayers());
        assertEquals(4, m.numKvHeads());
        assertEquals(128, m.headDim());
        assertEquals(3584, m.hiddenSize());
        assertEquals(32768, m.contextLength());
        assertEquals(2, m.bytesPerParam());
    }

    @Test
    void kvHeadsFallbackToAttentionHeads() {
        ModelMetadataExtractor ex = new ModelMetadataExtractor(uri -> null, MAPPER);
        var m = ex.parse("""
                {"num_hidden_layers":12,"num_attention_heads":12,"hidden_size":768,
                 "max_position_embeddings":1024}""");
        assertEquals(12, m.numKvHeads());
        assertEquals(64, m.headDim());
        assertNull(m.bytesPerParam());
    }

    @Test
    void enrichOnlyFillsNulls() {
        BaseModel model = new BaseModel();
        model.setModelUri("s3://maas-models/base-models/tenant-0/1/main/");
        model.setNumLayers(99);           // 已有值不应被覆盖
        model.setSizeBytes(2_000_000_000L);
        ModelMetadataExtractor ex = new ModelMetadataExtractor(uri -> CFG, MAPPER);
        assertTrue(ex.enrich(model));
        assertEquals(99, model.getNumLayers());
        assertEquals(4, model.getNumKvHeads());
        assertEquals(128, model.getHeadDim());
        assertEquals(3584, model.getHiddenSize());
        assertEquals(32768, model.getContextLength());
        // 参数量按 sizeBytes / bytesPerParam(2) 估算
        assertEquals(1_000_000_000L, model.getParameterCount());
    }

    @Test
    void enrichNoConfigReturnsFalse() {
        BaseModel model = new BaseModel();
        model.setModelUri("s3://b/p/");
        ModelMetadataExtractor ex = new ModelMetadataExtractor(uri -> null, MAPPER);
        assertFalse(ex.enrich(model));
    }
}
