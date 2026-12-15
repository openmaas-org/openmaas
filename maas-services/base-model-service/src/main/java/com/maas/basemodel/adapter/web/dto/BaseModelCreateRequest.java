/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 基模注册请求。
 *
 * <p>分层：adapter/web。source=hf 时必须提供 sourceRepoId。</p>
 */
@Schema(description = "基模注册请求")
public record BaseModelCreateRequest(
        @Schema(description = "基模显示名，不能为空", example = "Qwen2.5-7B-Instruct", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,

        @Schema(description = "模型家族: Qwen/Llama/DeepSeek/GLM", example = "Qwen")
        @Size(max = 32) String family,

        @Schema(description = "提供方", example = "Alibaba") @Size(max = 64) String provider,

        @Schema(description = "参数档位: 0.5B/7B/14B/70B/500B+", example = "7B")
        @Size(max = 16) String parameterScale,

        @Schema(description = "精确参数量（个）", example = "7615616512") @Positive Long parameterCount,

        @Schema(description = "许可证: apache/mit/llama/qwen/commercial/custom", example = "apache")
        @Size(max = 32) String licenseType,

        @Schema(description = "是否允许商用，默认 false", example = "true") Boolean licenseCommercialOk,

        @Schema(description = "上下文长度（tokens）", example = "32768") @Positive Integer contextLength,

        @Schema(description = "Transformer 层数（估算用）", example = "28") @Positive Integer numLayers,

        @Schema(description = "KV 注意力头数（估算用）", example = "4") @Positive Integer numKvHeads,

        @Schema(description = "注意力头维度（估算用）", example = "128") @Positive Integer headDim,

        @Schema(description = "隐藏层维度（估算用）", example = "3584") @Positive Integer hiddenSize,

        @Schema(description = "tokenizer 标识", example = "Qwen2Tokenizer") @Size(max = 64) String tokenizer,

        @Schema(description = "对话模板原文（Jinja）") String chatTemplate,

        @Schema(description = "量化格式: none/fp16/bf16/gptq/awq/gguf", example = "none")
        @Size(max = 16) String quantFormat,

        @Schema(description = "量化位宽: none/4/8/16/32", example = "4")
        @Size(max = 16) String quantBits,

        @Schema(description = "权重格式: safetensors/bin/gguf", example = "safetensors")
        @Size(max = 16) String weightFormat,

        @Schema(description = "来源: builtin/uploaded/hf/import，默认 hf", example = "hf")
        @Size(max = 16) String source,

        @Schema(description = "HuggingFace 仓库 ID，source=hf 时必填", example = "Qwen/Qwen2.5-7B-Instruct")
        @Size(max = 256) String sourceRepoId,

        @Schema(description = "HF 版本/commit，为空取默认分支", example = "main")
        @Size(max = 64) String sourceRevision,

        @Schema(description = "HF 镜像地址，为空用系统默认", example = "https://hf-mirror.com")
        @Size(max = 256) String mirrorEndpoint,

        @Schema(description = "模态: text/image/audio/video/multimodal", example = "text")
        @Size(max = 16) String modality,

        @Schema(description = "任务类型（HF pipeline_tag）", example = "text-generation")
        @Size(max = 48) String taskType,

        @Schema(description = "标签列表", example = "[\"chat\",\"general\"]")
        List<@Size(max = 128) String> tags,

        @Schema(description = "描述") String description,

        @Schema(description = "模型文件总大小（字节）", example = "15200000000") @Positive Long sizeBytes) {

    /**
     * 条件校验：source=hf 时 sourceRepoId 必填。
     *
     * @return 校验通过返回 true
     */
    @AssertTrue(message = "source=hf 时 sourceRepoId 必填")
    public boolean isHfRepoProvided() {
        return !"hf".equalsIgnoreCase(source) || (sourceRepoId != null && !sourceRepoId.isBlank());
    }
}
