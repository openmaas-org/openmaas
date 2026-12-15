/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.port.ModelConfigReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * 从模型 config.json 自动提取估算元数据（num_layers/num_kv_heads/head_dim/hidden_size/context_length）。
 *
 * <p>分层：app。仅填充为空字段，不覆盖人工录入值；解析失败静默降级（F7 之外的元数据自动化）。</p>
 */
@Service
public class ModelMetadataExtractor {

    private static final Logger log = LoggerFactory.getLogger(ModelMetadataExtractor.class);

    private final ModelConfigReader configReader;
    private final ObjectMapper objectMapper;

    public ModelMetadataExtractor(ModelConfigReader configReader, ObjectMapper objectMapper) {
        this.configReader = configReader;
        this.objectMapper = objectMapper;
    }

    /** 从 config.json 解析出的元数据。 */
    public record ConfigMeta(Integer numLayers, Integer numKvHeads, Integer headDim,
                             Integer hiddenSize, Integer contextLength, Integer bytesPerParam) {
    }

    /**
     * 解析 HF transformers config.json 文本。
     *
     * @param json config.json 文本
     * @return 解析结果；无法解析返回 null
     */
    public ConfigMeta parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            Integer layers = intOrNull(root, "num_hidden_layers");
            Integer attnHeads = intOrNull(root, "num_attention_heads");
            Integer kvHeads = intOrNull(root, "num_key_value_heads");
            if (kvHeads == null) {
                kvHeads = attnHeads;
            }
            Integer hidden = intOrNull(root, "hidden_size");
            Integer headDim = intOrNull(root, "head_dim");
            if (headDim == null && hidden != null && attnHeads != null && attnHeads > 0) {
                headDim = hidden / attnHeads;
            }
            Integer ctx = intOrNull(root, "max_position_embeddings");
            Integer bytesPerParam = bytesPerParam(root.path("torch_dtype").asText(null));
            return new ConfigMeta(layers, kvHeads, headDim, hidden, ctx, bytesPerParam);
        } catch (Exception ex) {  // noqa: BLE001 - 异常配置
            log.debug("[META EXTRACT] parse config.json failed: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * 用 config.json 填充基模为空的估算字段（不覆盖已有值）。
     *
     * @param model 基模实体
     * @return 是否有字段被填充
     */
    public boolean enrich(BaseModel model) {
        if (model == null || model.getModelUri() == null || model.getModelUri().isBlank()) {
            return false;
        }
        ConfigMeta meta = parse(configReader.readConfig(model.getModelUri()));
        if (meta == null) {
            return false;
        }
        boolean changed = false;
        if (model.getNumLayers() == null && meta.numLayers() != null) {
            model.setNumLayers(meta.numLayers());
            changed = true;
        }
        if (model.getNumKvHeads() == null && meta.numKvHeads() != null) {
            model.setNumKvHeads(meta.numKvHeads());
            changed = true;
        }
        if (model.getHeadDim() == null && meta.headDim() != null) {
            model.setHeadDim(meta.headDim());
            changed = true;
        }
        if (model.getHiddenSize() == null && meta.hiddenSize() != null) {
            model.setHiddenSize(meta.hiddenSize());
            changed = true;
        }
        if (model.getContextLength() == null && meta.contextLength() != null) {
            model.setContextLength(meta.contextLength());
            changed = true;
        }
        if (model.getParameterCount() == null && model.getSizeBytes() != null && model.getSizeBytes() > 0) {
            int bpp = meta.bytesPerParam() == null ? 2 : meta.bytesPerParam();
            model.setParameterCount(model.getSizeBytes() / bpp);
            changed = true;
        }
        if (changed) {
            log.info("[META EXTRACT] enriched baseModelId={} layers={} kvHeads={} headDim={} hidden={} ctx={}",
                    model.getId(), model.getNumLayers(), model.getNumKvHeads(), model.getHeadDim(),
                    model.getHiddenSize(), model.getContextLength());
        }
        return changed;
    }

    private static Integer intOrNull(JsonNode root, String field) {
        JsonNode n = root.path(field);
        return n.isNumber() ? n.asInt() : null;
    }

    /** torch_dtype → 每参数字节（fp16/bf16=2，fp32=4）。 */
    private static Integer bytesPerParam(String dtype) {
        if (dtype == null) {
            return null;
        }
        String d = dtype.toLowerCase(Locale.ROOT);
        if (d.contains("32")) {
            return 4;
        }
        if (d.contains("16") || d.contains("bfloat")) {
            return 2;
        }
        return null;
    }
}
