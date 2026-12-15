/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

/** 压缩任务创建请求。 */
@Schema(description = "压缩任务创建请求")
public record CompressJobCreateRequest(
        @Schema(description = "任务名", example = "qwen-awq-int4", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank @Size(max = 128) String name,
        @Schema(description = "源基模 ID，与 sourceArtifactId 至少一个", example = "1912000000000001") Long sourceModelId,
        @Schema(description = "源制品 ID，与 sourceModelId 至少一个", example = "2103000000000001") Long sourceArtifactId,
        @Schema(description = "方法: awq/gptq/prune/distill", example = "awq") @Size(max = 16) String method,
        @Schema(description = "目标量化: int4/int8/fp16", example = "int4") @Size(max = 16) String targetQuant,
        @Schema(description = "校准集数据集 ID，可空") Long calibrationDatasetId,
        @Schema(description = "压缩参数") Map<String, Object> config,
        @Schema(description = "资源规格") Map<String, Object> resourceSpec,
        @Schema(description = "无兼容 worker 时是否快速失败；默认 false 保持 pending") Boolean failFast) {
}
