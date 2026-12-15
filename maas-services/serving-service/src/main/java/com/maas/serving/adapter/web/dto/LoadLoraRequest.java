/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 加载/切换 LoRA 请求。
 *
 * <p>分层：adapter/web。adapter 只能来自平台制品，不接受 lora_path。</p>
 */
@Schema(description = "加载 LoRA 请求")
public record LoadLoraRequest(
        @Schema(description = "LoRA 制品 ID", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull Long artifactId,

        @Schema(description = "LoRA 名称，可空（取制品名）")
        @Size(max = 128) String loraName) {
}
